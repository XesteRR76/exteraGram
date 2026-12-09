package com.exteragram.messenger.proxy;

import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.FileLog;
import org.telegram.tgnet.ConnectionsManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Represents a normalized VLESS outbound configuration backed by the canonical
 * JSON schema validated by vless-core (Xray-core). Preserves extended parameters
 * and unknown query attributes across UI edits.
 */
public final class VlessProfile {

    private final JSONObject root;

    public VlessProfile(JSONObject root) {
        this.root = root != null ? root : new JSONObject();
    }

    public static VlessProfile fromJson(String json) {
        if (TextUtils.isEmpty(json)) {
            return new VlessProfile(createDefaultJson());
        }
        try {
            return new VlessProfile(new JSONObject(json));
        } catch (JSONException e) {
            FileLog.e(e);
            return new VlessProfile(createDefaultJson());
        }
    }

    public static VlessProfile createDefault() {
        return new VlessProfile(createDefaultJson());
    }

    private static JSONObject createDefaultJson() {
        JSONObject obj = new JSONObject();
        try {
            obj.put("port", 443);
            obj.put("encryption", "none");
            obj.put("network", "raw");
            obj.put("security", "reality");
            obj.put("fp", "chrome");
        } catch (JSONException ignored) {
        }
        return obj;
    }

    public String getName() {
        return root.optString("name", "");
    }

    public void setName(String value) {
        putOrRemove("name", value);
    }

    public String getAddress() {
        return root.optString("address", "");
    }

    public void setAddress(String value) {
        putOrRemove("address", value);
    }

    public int getPort() {
        return root.optInt("port", 443);
    }

    public void setPort(int port) {
        try {
            if (port > 0) {
                root.put("port", port);
            } else {
                root.remove("port");
            }
        } catch (JSONException ignored) {
        }
    }

    public String getUuid() {
        return root.optString("uuid", "");
    }

    public void setUuid(String value) {
        putOrRemove("uuid", value != null ? value.trim() : "");
    }

    public String getEncryption() {
        String enc = root.optString("encryption", "none");
        return TextUtils.isEmpty(enc) ? "none" : enc;
    }

    public void setEncryption(String value) {
        putOrRemove("encryption", TextUtils.isEmpty(value) ? "none" : value.trim());
    }

    public String getNetwork() {
        String net = root.optString("network", "raw").toLowerCase(Locale.US);
        if ("tcp".equals(net) || TextUtils.isEmpty(net)) {
            return "raw";
        }
        return net;
    }

    public void setNetwork(String value) {
        String norm = value == null ? "raw" : value.trim().toLowerCase(Locale.US);
        if ("tcp".equals(norm) || TextUtils.isEmpty(norm)) {
            norm = "raw";
        }
        putOrRemove("network", norm);
    }

    public String getSecurity() {
        String sec = root.optString("security", "tls").toLowerCase(Locale.US);
        return TextUtils.isEmpty(sec) ? "tls" : sec;
    }

    public void setSecurity(String value) {
        String norm = value == null ? "tls" : value.trim().toLowerCase(Locale.US);
        putOrRemove("security", norm);
    }

    public String getFlow() {
        return root.optString("flow", "");
    }

    public void setFlow(String value) {
        putOrRemove("flow", value != null ? value.trim() : "");
    }

    public String getSni() {
        return root.optString("sni", "");
    }

    public void setSni(String value) {
        putOrRemove("sni", value != null ? value.trim() : "");
    }

    public String getFp() {
        return root.optString("fp", "");
    }

    public void setFp(String value) {
        putOrRemove("fp", value != null ? value.trim() : "");
    }

    public String getAlpnCsv() {
        JSONArray arr = root.optJSONArray("alpn");
        if (arr == null || arr.length() == 0) {
            return "";
        }
        List<String> items = new ArrayList<>(arr.length());
        for (int i = 0; i < arr.length(); i++) {
            String s = arr.optString(i, "").trim();
            if (!TextUtils.isEmpty(s)) {
                items.add(s);
            }
        }
        return TextUtils.join(",", items);
    }

    public void setAlpnCsv(String csv) {
        if (TextUtils.isEmpty(csv) || TextUtils.isEmpty(csv.trim())) {
            root.remove("alpn");
            return;
        }
        JSONArray arr = new JSONArray();
        for (String part : csv.split(",")) {
            String trimmed = part.trim();
            if (!TextUtils.isEmpty(trimmed)) {
                arr.put(trimmed);
            }
        }
        try {
            if (arr.length() > 0) {
                root.put("alpn", arr);
            } else {
                root.remove("alpn");
            }
        } catch (JSONException ignored) {
        }
    }

    public String getPbk() {
        return root.optString("pbk", "");
    }

    public void setPbk(String value) {
        putOrRemove("pbk", value != null ? value.trim() : "");
    }

    public String getSid() {
        return root.optString("sid", "");
    }

    public void setSid(String value) {
        putOrRemove("sid", value != null ? value.trim() : "");
    }

    public String getSpx() {
        return root.optString("spx", "");
    }

    public void setSpx(String value) {
        putOrRemove("spx", value != null ? value.trim() : "");
    }

    public String getHost() {
        return root.optString("host", "");
    }

    public void setHost(String value) {
        putOrRemove("host", value != null ? value.trim() : "");
    }

    public String getPath() {
        return root.optString("path", "");
    }

    public void setPath(String value) {
        putOrRemove("path", value != null ? value.trim() : "");
    }

    public String getMode() {
        return root.optString("mode", "");
    }

    public void setMode(String value) {
        putOrRemove("mode", value != null ? value.trim() : "");
    }

    public String getExtraJson() {
        Object extra = root.opt("extra");
        if (extra == null || extra == JSONObject.NULL) {
            return "";
        }
        return extra.toString();
    }

    public boolean setExtraJson(String rawJson) {
        if (TextUtils.isEmpty(rawJson) || TextUtils.isEmpty(rawJson.trim())) {
            root.remove("extra");
            return true;
        }
        try {
            Object parsed = new org.json.JSONTokener(rawJson.trim()).nextValue();
            if (!(parsed instanceof JSONObject)) {
                return false;
            }
            root.put("extra", parsed);
            return true;
        } catch (JSONException ignored) {
            return false;
        }
    }

    public String getFmJson() {
        Object fm = root.opt("fm");
        if (fm == null || fm == JSONObject.NULL) {
            return "";
        }
        return fm.toString();
    }

    public boolean setFmJson(String rawJson) {
        if (TextUtils.isEmpty(rawJson) || TextUtils.isEmpty(rawJson.trim())) {
            root.remove("fm");
            return true;
        }
        try {
            Object parsed = new org.json.JSONTokener(rawJson.trim()).nextValue();
            if (!(parsed instanceof JSONObject)) {
                return false;
            }
            JSONObject obj = (JSONObject) parsed;
            if (obj.length() == 0) {
                root.remove("fm");
            } else {
                root.put("fm", obj);
            }
            return true;
        } catch (JSONException ignored) {
            return false;
        }
    }

    public static final String FRAG_MODE_OFF = "off";
    public static final String FRAG_MODE_FRAGMENT = "fragment";
    public static final String FRAG_MODE_CUSTOM = "custom";

    public String getFragmentMode() {
        JSONObject fm = root.optJSONObject("fm");
        if (fm == null || fm.length() == 0) {
            return FRAG_MODE_OFF;
        }
        if (fm.length() == 1 && fm.has("tcp")) {
            org.json.JSONArray tcp = fm.optJSONArray("tcp");
            if (tcp != null && tcp.length() == 1) {
                JSONObject item = tcp.optJSONObject(0);
                if (item != null && "fragment".equalsIgnoreCase(item.optString("type")) && item.length() <= 2) {
                    return FRAG_MODE_FRAGMENT;
                }
            }
        }
        return FRAG_MODE_CUSTOM;
    }

    private JSONObject getFragmentSettings() {
        JSONObject fm = root.optJSONObject("fm");
        if (fm == null) {
            return null;
        }
        org.json.JSONArray tcp = fm.optJSONArray("tcp");
        if (tcp == null) {
            return null;
        }
        for (int i = 0; i < tcp.length(); i++) {
            JSONObject item = tcp.optJSONObject(i);
            if (item != null && "fragment".equalsIgnoreCase(item.optString("type"))) {
                return item.optJSONObject("settings");
            }
        }
        return null;
    }

    private static String optNonNull(JSONObject obj, String key) {
        if (obj == null || obj.isNull(key)) {
            return "";
        }
        return obj.optString(key, "");
    }

    public String getFragmentPackets() {
        return optNonNull(getFragmentSettings(), "packets");
    }

    public String getFragmentLength() {
        return optNonNull(getFragmentSettings(), "length");
    }

    public String getFragmentDelay() {
        return optNonNull(getFragmentSettings(), "delay");
    }

    public String getFragmentMaxSplit() {
        return optNonNull(getFragmentSettings(), "maxSplit");
    }

    public void setFragmentConfig(String packets, String length, String delay, String maxSplit) {
        try {
            JSONObject settings = new JSONObject();
            if (!TextUtils.isEmpty(packets)) settings.put("packets", packets.trim());
            if (!TextUtils.isEmpty(length)) settings.put("length", length.trim());
            if (!TextUtils.isEmpty(delay)) settings.put("delay", delay.trim());
            if (!TextUtils.isEmpty(maxSplit)) settings.put("maxSplit", maxSplit.trim());
            if (settings.length() == 0) {
                root.remove("fm");
                return;
            }
            JSONObject mask = new JSONObject();
            mask.put("type", "fragment");
            mask.put("settings", settings);
            org.json.JSONArray tcp = new org.json.JSONArray();
            tcp.put(mask);
            JSONObject fm = new JSONObject();
            fm.put("tcp", tcp);
            root.put("fm", fm);
        } catch (JSONException ignored) {
        }
    }

    public List<String> getWarnings() {
        List<String> list = new ArrayList<>();
        JSONArray arr = root.optJSONArray("warnings");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String w = arr.optString(i, "");
                if (!TextUtils.isEmpty(w)) {
                    list.add(w);
                }
            }
        }
        return list;
    }

    public String toJsonString() {
        return root.toString();
    }

    public String getSummaryBadge() {
        String net = "xhttp".equalsIgnoreCase(getNetwork()) ? "XHTTP" : "TCP";
        if ("xhttp".equalsIgnoreCase(getNetwork()) && !TextUtils.isEmpty(getMode())) {
            net = net + "(" + getMode() + ")";
        }
        String sec = "reality".equalsIgnoreCase(getSecurity()) ? "REALITY" : "TLS";
        String flow = getFlow();
        if (!TextUtils.isEmpty(flow)) {
            return net + " · " + sec + " · " + flow;
        }
        return net + " · " + sec;
    }

    public static String maskedUuid(String uuid) {
        if (TextUtils.isEmpty(uuid)) {
            return "";
        }
        if (uuid.length() <= 10) {
            return "***";
        }
        return uuid.substring(0, 4) + "…" + uuid.substring(uuid.length() - 4);
    }

    public static String[] parseAndValidate(String input) {
        return ConnectionsManager.vlessValidateConfig(input);
    }

    public static String[] validateJson(String json) {
        return ConnectionsManager.vlessValidateConfig(json);
    }

    public String rootOpt(String key) {
        return root.optString(key, "");
    }

    public void putOpt(String key, String value) {
        putOrRemove(key, value);
    }

    private void putOrRemove(String key, String value) {
        try {
            if (TextUtils.isEmpty(value)) {
                root.remove(key);
            } else {
                root.put(key, value);
            }
        } catch (JSONException ignored) {
        }
    }
}
