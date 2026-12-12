package io.latchkey.bridge;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

final class LanProxy {
    private LanProxy() {
    }

    static JSONObject handle(Context context, String op, JSONObject request)
            throws RpcError, LanException {
        if ("lan-list".equals(op)) {
            return handleList(context);
        }
        if ("lan-status".equals(op)) {
            return handleStatus(context, request);
        }
        if ("lan-revoke".equals(op)) {
            return handleRevoke(context, request);
        }
        if ("lan-rpc".equals(op)) {
            return handleRpc(context, request);
        }
        throw new RpcError("BAD_OP", "unknown lan proxy operation");
    }

    private static JSONObject handleList(Context context) {
        List<LanStore.Peer> inbound = LanStore.list(context, LanStore.DIR_IN);
        List<LanStore.Peer> outbound = LanStore.list(context, LanStore.DIR_OUT);
        JSONArray peers = new JSONArray();
        for (LanStore.Peer peer : inbound) {
            peers.put(peerJson(peer));
        }
        for (LanStore.Peer peer : outbound) {
            peers.put(peerJson(peer));
        }
        JSONObject response = Json.obj();
        Json.put(response, "ok", true);
        Json.put(response, "peers", peers);
        return response;
    }

    private static JSONObject handleStatus(Context context, JSONObject request) {
        String id = request.optString("peer", "");
        JSONObject out = Json.obj();
        Json.put(out, "ok", true);
        if (id.length() == 0) {
            Json.put(out, "status", PeerStatus.UNKNOWN);
            return out;
        }
        if (LanStore.findOutbound(context, id) == null) {
            boolean inbound = false;
            List<LanStore.Peer> rows = LanStore.list(context, LanStore.DIR_IN);
            for (int i = 0; i < rows.size(); i++) {
                if (id.equals(rows.get(i).id)) inbound = true;
            }
            Json.put(out, "status", inbound ? PeerStatus.UNKNOWN : PeerStatus.OFFLINE);
            return out;
        }
        long timeout = request.optLong("timeout", 2500L);
        timeout = Math.max(1000L, Math.min(timeout, 8000L));
        JSONObject ping = Json.obj();
        Json.put(ping, "v", 1);
        Json.put(ping, "id", request.optString("id", "status"));
        Json.put(ping, "ts", System.currentTimeMillis());
        Json.put(ping, "op", "ping");
        try {
            JSONObject response = LanPairingManager.performRpc(context, id, ping, timeout);
            Json.put(out, "status", response.optBoolean("ok", false)
                    ? PeerStatus.ONLINE : PeerStatus.OFFLINE);
        } catch (Exception failure) {
            EventLog.warn("lan", "probe-failed",
                    "LAN peer probe failed id=" + id + ": " + failure.getMessage());
            Json.put(out, "status", PeerStatus.OFFLINE);
        }
        return out;
    }

    private static JSONObject peerJson(LanStore.Peer peer) {
        JSONObject out = Json.obj();
        Json.put(out, "status", PeerStatus.effective("lan", peer.id, peer.lastSeen));
        Json.put(out, "id", peer.id);
        Json.put(out, "cid", peer.cid);
        Json.put(out, "name", peer.name);
        Json.put(out, "dir", peer.dir);
        Json.put(out, "ip", peer.ip);
        Json.put(out, "port", peer.port);
        Json.put(out, "created", peer.created);
        Json.put(out, "lastSeen", peer.lastSeen);
        Json.put(out, "caps", peer.caps);
        Json.put(out, "fingerprint", peer.fingerprint);
        return out;
    }

    private static JSONObject handleRevoke(Context context, JSONObject request)
            throws RpcError {
        String peerId = request.optString("peer", "");
        if (peerId.length() == 0) {
            throw new RpcError("BAD_REQUEST", "missing peer id");
        }
        boolean inbound = LanStore.revoke(context, peerId, LanStore.DIR_IN);
        boolean outbound = LanStore.revoke(context, peerId, LanStore.DIR_OUT);
        if (inbound) {
            LanPairingManager.invalidate();
        }
        JSONObject response = Json.obj();
        Json.put(response, "ok", true);
        Json.put(response, "revoked", inbound || outbound);
        return response;
    }

    private static JSONObject handleRpc(Context context, JSONObject request)
            throws RpcError, LanException {
        String peerId = request.optString("peer", "");
        if (peerId.length() == 0) {
            throw new RpcError("BAD_REQUEST", "missing peer id");
        }
        JSONObject inner = request.optJSONObject("req");
        if (inner == null) {
            throw new RpcError("BAD_REQUEST", "missing req object");
        }
        return LanPairingManager.performRpc(context, peerId, inner);
    }
}
