#include "VlessTransport.h"
#include "ConnectionSocket.h"
#include "ConnectionsManager.h"
#include "FileLog.h"

#include <condition_variable>
#include <functional>
#include <queue>
#include <thread>
#include <unordered_map>
#include <vector>

namespace {

class WorkerPool {
public:
    explicit WorkerPool(size_t threadCount) {
        threads.reserve(threadCount);
        for (size_t i = 0; i < threadCount; ++i) {
            threads.emplace_back([this]() { runLoop(); });
        }
    }

    ~WorkerPool() {
        {
            std::lock_guard<std::mutex> lock(mu);
            stopping = true;
        }
        cv.notify_all();
        for (auto &t : threads) {
            if (t.joinable()) {
                t.join();
            }
        }
    }

    void post(std::function<void()> task) {
        {
            std::lock_guard<std::mutex> lock(mu);
            if (stopping) {
                return;
            }
            tasks.push(std::move(task));
        }
        cv.notify_one();
    }

private:
    void runLoop() {
        while (true) {
            std::function<void()> task;
            {
                std::unique_lock<std::mutex> lock(mu);
                cv.wait(lock, [this]() { return stopping || !tasks.empty(); });
                if (stopping && tasks.empty()) {
                    return;
                }
                task = std::move(tasks.front());
                tasks.pop();
            }
            task();
        }
    }

    std::mutex mu;
    std::condition_variable cv;
    std::queue<std::function<void()>> tasks;
    std::vector<std::thread> threads;
    bool stopping = false;
};

WorkerPool &vlessWorkerPool() {
    static WorkerPool *pool = new WorkerPool(6);
    return *pool;
}

std::mutex g_engineMu;
vless_engine_t g_engine = 0;
std::string g_lastAppliedConfig;

std::mutex g_registryMu;
std::atomic<uint64_t> g_nextChannelId{1};
std::unordered_map<uint64_t, std::weak_ptr<VlessChannel>> g_channels;

void registerChannel(uint64_t id, const std::shared_ptr<VlessChannel> &channel) {
    std::lock_guard<std::mutex> lock(g_registryMu);
    g_channels[id] = channel;
}

std::shared_ptr<VlessChannel> lookupChannel(uint64_t id) {
    std::lock_guard<std::mutex> lock(g_registryMu);
    auto it = g_channels.find(id);
    if (it == g_channels.end()) {
        return nullptr;
    }
    return it->second.lock();
}

void unregisterChannel(uint64_t id) {
    std::lock_guard<std::mutex> lock(g_registryMu);
    g_channels.erase(id);
}

std::string readCStringBuffer(const char *buf) {
    return buf != nullptr ? std::string(buf) : std::string();
}

template <typename Fn>
int32_t callStringOutWithGrow(Fn &&fn, std::string &out) {
    int32_t cap = 65536;
    for (int attempt = 0; attempt < 4; ++attempt) {
        std::vector<char> buf((size_t) cap, '\0');
        int32_t rc = fn(buf.data(), cap);
        if (rc != VLESS_ERR_BUFFER_TOO_SMALL) {
            out.assign(buf.data());
            return rc;
        }
        cap *= 2;
    }
    return VLESS_ERR_BUFFER_TOO_SMALL;
}

} // namespace

VlessChannel::VlessChannel(int32_t inst, ConnectionSocket *sock, uint64_t id)
    : instanceNum(inst), channelId(id), owner(sock) {
}

VlessChannel::~VlessChannel() {
    unregisterChannel(channelId);
    vless_conn_t handleToClose = 0;
    {
        std::lock_guard<std::mutex> lock(mu);
        handleToClose = connHandle;
        connHandle = 0;
    }
    if (handleToClose != 0) {
        vless_core_close(handleToClose);
    }
}

void VlessChannel::closeFromOwner() {
    cancelled.store(true, std::memory_order_release);
    connected.store(false, std::memory_order_release);
    owner = nullptr;
    unregisterChannel(channelId);

    vless_conn_t handleToClose = 0;
    {
        std::lock_guard<std::mutex> lock(mu);
        handleToClose = connHandle;
        connHandle = 0;
    }
    if (handleToClose != 0) {
        vlessWorkerPool().post([handleToClose]() {
            vless_core_close(handleToClose);
        });
    }
}

bool VlessChannel::isConnected() const {
    return connected.load(std::memory_order_acquire) && !cancelled.load(std::memory_order_acquire);
}

int32_t VlessChannel::readNonBlocking(uint8_t *buf, int32_t cap) {
    vless_conn_t h = 0;
    {
        std::lock_guard<std::mutex> lock(mu);
        h = connHandle;
    }
    if (h == 0 || cancelled.load(std::memory_order_acquire)) {
        return VLESS_ERR_CLOSED;
    }
    return vless_core_read(h, buf, cap, 0);
}

int32_t VlessChannel::writeNonBlocking(const uint8_t *data, int32_t len) {
    vless_conn_t h = 0;
    {
        std::lock_guard<std::mutex> lock(mu);
        h = connHandle;
    }
    if (h == 0 || cancelled.load(std::memory_order_acquire)) {
        return VLESS_ERR_CLOSED;
    }
    return vless_core_write(h, data, len, 0);
}

std::string VlessChannel::getLastError() const {
    std::lock_guard<std::mutex> lock(mu);
    return lastError;
}

void VlessChannel::finishDial(vless_conn_t handle, const std::string &errText) {
    if (cancelled.load(std::memory_order_acquire)) {
        if (handle != 0) {
            vless_core_close(handle);
        }
        unregisterChannel(channelId);
        return;
    }

    if (handle == 0) {
        {
            std::lock_guard<std::mutex> lock(mu);
            lastError = errText;
        }
        enqueueEvents(VLESS_EVENT_ERROR);
        return;
    }

    {
        std::unique_lock<std::mutex> lock(mu);
        if (cancelled.load(std::memory_order_acquire)) {
            connHandle = 0;
            lock.unlock();
            vless_core_close(handle);
            unregisterChannel(channelId);
            return;
        }
        connHandle = handle;
        connected.store(true, std::memory_order_release);
    }

    int32_t rc = vless_core_set_event_callback(handle, &VlessTransport::onCoreEvent, (uintptr_t) channelId);
    if (rc != VLESS_OK) {
        enqueueEvents(VLESS_EVENT_ERROR);
    }
}

void VlessChannel::enqueueEvents(uint32_t events) {
    if (events == 0 || cancelled.load(std::memory_order_acquire)) {
        return;
    }
    pendingEvents.fetch_or(events, std::memory_order_acq_rel);
    if (!notifyScheduled.exchange(true, std::memory_order_acq_rel)) {
        auto self = shared_from_this();
        ConnectionsManager::getInstance(instanceNum).scheduleTask([self]() {
            self->drainEventsOnNetworkThread();
        });
    }
}

void VlessChannel::drainEventsOnNetworkThread() {
    notifyScheduled.store(false, std::memory_order_release);
    uint32_t events = pendingEvents.exchange(0, std::memory_order_acq_rel);
    if (cancelled.load(std::memory_order_acquire) || owner == nullptr || events == 0) {
        return;
    }
    owner->onVlessEvents(events);
}

vless_engine_t VlessTransport::ensureEngine() {
    std::lock_guard<std::mutex> lock(g_engineMu);
    if (g_engine != 0) {
        return g_engine;
    }
    int32_t rc = vless_core_init();
    if (rc != VLESS_OK) {
        if (LOGS_ENABLED) DEBUG_E("vless_core_init failed: %d", rc);
        return 0;
    }
    g_engine = vless_core_create();
    if (g_engine == 0) {
        if (LOGS_ENABLED) DEBUG_E("vless_core_create failed: %s", getLastError(0).c_str());
    }
    return g_engine;
}

int32_t VlessTransport::applyConfig(const std::string &configJson) {
    if (configJson.empty()) {
        std::lock_guard<std::mutex> lock(g_engineMu);
        g_lastAppliedConfig.clear();
        return VLESS_OK;
    }
    vless_engine_t engine = ensureEngine();
    if (engine == 0) {
        return VLESS_ERR_NOT_INITIALIZED;
    }
    std::lock_guard<std::mutex> lock(g_engineMu);
    if (g_lastAppliedConfig == configJson) {
        return VLESS_OK;
    }
    int32_t rc = vless_core_apply_config(engine, configJson.c_str());
    if (rc == VLESS_OK) {
        g_lastAppliedConfig = configJson;
    } else if (LOGS_ENABLED) {
        DEBUG_E("vless_core_apply_config failed (%d): %s", rc, getLastError(engine).c_str());
    }
    return rc;
}

int32_t VlessTransport::setDnsServers(const std::string &csvServers) {
    vless_engine_t engine = ensureEngine();
    (void) engine;
    return vless_core_set_dns_servers(csvServers.c_str());
}

int32_t VlessTransport::validateConfig(const std::string &input, std::string &outJson, std::string &outErr) {
    ensureEngine();
    outJson.clear();
    outErr.clear();
    std::vector<char> errBuf(4096, '\0');
    int32_t rc = callStringOutWithGrow([&](char *buf, int32_t cap) {
        return vless_core_validate_config(input.c_str(), buf, cap, errBuf.data(), (int32_t) errBuf.size());
    }, outJson);
    outErr = readCStringBuffer(errBuf.data());
    return rc;
}

int32_t VlessTransport::parseLink(const std::string &input, std::string &outJson, std::string &outErr) {
    ensureEngine();
    outJson.clear();
    outErr.clear();
    std::vector<char> errBuf(4096, '\0');
    int32_t rc = callStringOutWithGrow([&](char *buf, int32_t cap) {
        return vless_core_parse_link(input.c_str(), buf, cap, errBuf.data(), (int32_t) errBuf.size());
    }, outJson);
    outErr = readCStringBuffer(errBuf.data());
    return rc;
}

int32_t VlessTransport::buildLink(const std::string &profileJson, std::string &outLink, std::string &outErr) {
    ensureEngine();
    outLink.clear();
    outErr.clear();
    std::vector<char> errBuf(4096, '\0');
    int32_t rc = callStringOutWithGrow([&](char *buf, int32_t cap) {
        return vless_core_build_link(profileJson.c_str(), buf, cap, errBuf.data(), (int32_t) errBuf.size());
    }, outLink);
    outErr = readCStringBuffer(errBuf.data());
    return rc;
}

int32_t VlessTransport::probe(const std::string &configInput, const std::string &targetHost, uint16_t targetPort, uint32_t timeoutMs, std::string &outReportJson) {
    vless_engine_t engine = ensureEngine();
    if (engine == 0) {
        return VLESS_ERR_NOT_INITIALIZED;
    }
    outReportJson.clear();
    return callStringOutWithGrow([&](char *buf, int32_t cap) {
        return vless_core_probe(engine, configInput.c_str(), targetHost.empty() ? nullptr : targetHost.c_str(), targetPort, timeoutMs, buf, cap);
    }, outReportJson);
}

std::string VlessTransport::getStatsJson() {
    vless_engine_t engine = ensureEngine();
    if (engine == 0) {
        return "{}";
    }
    std::string out;
    if (callStringOutWithGrow([&](char *buf, int32_t cap) {
        return vless_core_get_stats(engine, buf, cap);
    }, out) != VLESS_OK) {
        return "{}";
    }
    return out;
}

std::string VlessTransport::getLogs() {
    std::string out;
    callStringOutWithGrow([&](char *buf, int32_t cap) {
        return vless_core_get_logs(buf, cap);
    }, out);
    return out;
}

std::string VlessTransport::getLastError(uint64_t handle) {
    std::vector<char> buf(4096, '\0');
    if (vless_core_get_last_error(handle, buf.data(), (int32_t) buf.size()) == VLESS_OK) {
        return std::string(buf.data());
    }
    return std::string();
}

std::string VlessTransport::getVersion() {
    const char *v = vless_core_get_version();
    return v != nullptr ? std::string(v) : std::string();
}

std::shared_ptr<VlessChannel> VlessTransport::connectAsync(
    int32_t instanceNum,
    ConnectionSocket *owner,
    const std::string &targetHost,
    uint16_t targetPort,
    const std::string &configJson,
    uint32_t timeoutMs
) {
    if (owner == nullptr || targetHost.empty() || targetPort == 0 || configJson.empty()) {
        return nullptr;
    }
    uint64_t id = g_nextChannelId.fetch_add(1, std::memory_order_relaxed);
    std::shared_ptr<VlessChannel> channel(new VlessChannel(instanceNum, owner, id));
    registerChannel(id, channel);

    vlessWorkerPool().post([channel, targetHost, targetPort, configJson, timeoutMs]() {
        if (channel->cancelled.load(std::memory_order_acquire)) {
            unregisterChannel(channel->channelId);
            return;
        }
        vless_engine_t engine = ensureEngine();
        if (engine == 0) {
            channel->finishDial(0, "vless-core engine unavailable");
            return;
        }
        vless_conn_t h = vless_core_connect(
            engine,
            targetHost.c_str(),
            targetPort,
            configJson.c_str(),
            timeoutMs == 0 ? 12000 : timeoutMs);
        std::string errText;
        if (h == 0) {
            errText = getLastError(engine);
            if (LOGS_ENABLED) {
                DEBUG_E("vless_core_connect(%s:%hu) failed: %s", targetHost.c_str(), targetPort, errText.c_str());
            }
        }
        channel->finishDial(h, errText);
    });

    return channel;
}

void VlessTransport::onCoreEvent(vless_conn_t /*conn*/, uint32_t events, uintptr_t userData) {
    std::shared_ptr<VlessChannel> ch = lookupChannel((uint64_t) userData);
    if (ch != nullptr) {
        ch->enqueueEvents(events);
    }
}
