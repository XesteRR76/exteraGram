#ifndef VLESSTRANSPORT_H
#define VLESSTRANSPORT_H

#include <atomic>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include "../vlesscore/vless_core.h"

class ConnectionSocket;

class VlessChannel : public std::enable_shared_from_this<VlessChannel> {
public:
    ~VlessChannel();

    void closeFromOwner();
    bool isConnected() const;
    int32_t readNonBlocking(uint8_t *buf, int32_t cap);
    int32_t writeNonBlocking(const uint8_t *data, int32_t len);
    std::string getLastError() const;

private:
    VlessChannel(int32_t instanceNum, ConnectionSocket *owner, uint64_t channelId);

    void finishDial(vless_conn_t handle, const std::string &errText);
    void enqueueEvents(uint32_t events);
    void drainEventsOnNetworkThread();

    const int32_t instanceNum;
    const uint64_t channelId;

    mutable std::mutex mu;
    vless_conn_t connHandle = 0;
    std::string lastError;

    // owner is only mutated and read on ConnectionsManager(instanceNum)'s network thread.
    ConnectionSocket *owner = nullptr;
    std::atomic<bool> cancelled{false};
    std::atomic<bool> connected{false};
    std::atomic<uint32_t> pendingEvents{0};
    std::atomic<bool> notifyScheduled{false};

    friend class VlessTransport;
};

class VlessTransport {
public:
    static vless_engine_t ensureEngine();
    static int32_t applyConfig(const std::string &configJson);
    static int32_t setDnsServers(const std::string &csvServers);

    static int32_t validateConfig(const std::string &input, std::string &outJson, std::string &outErr);
    static int32_t parseLink(const std::string &input, std::string &outJson, std::string &outErr);
    static int32_t buildLink(const std::string &profileJson, std::string &outLink, std::string &outErr);
    static int32_t probe(const std::string &configInput, const std::string &targetHost, uint16_t targetPort, uint32_t timeoutMs, std::string &outReportJson);

    static std::string getStatsJson();
    static std::string getLogs();
    static std::string getLastError(uint64_t handle = 0);
    static std::string getVersion();

    static std::shared_ptr<VlessChannel> connectAsync(
        int32_t instanceNum,
        ConnectionSocket *owner,
        const std::string &targetHost,
        uint16_t targetPort,
        const std::string &configJson,
        uint32_t timeoutMs);

private:
    static void onCoreEvent(vless_conn_t conn, uint32_t events, uintptr_t userData);
    friend class VlessChannel;
};

#endif
