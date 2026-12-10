package io.latchkey.bridge;

import android.bluetooth.BluetoothAdapter;
import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.List;

/** Loopback-only proxy for paired Bluetooth peers. */
final class BtProxy {
    private BtProxy() {
    }

    static JSONObject handle(Context context, String op, JSONObject request)
            throws RpcError {
        if ("bt-list".equals(op)) {
            return handleList(context);
        }
        if ("bt-status".equals(op)) {
            return handleStatus(context, request);
        }
        if ("bt-revoke".equals(op)) {
            return handleRevoke(context, request);
        }
        if ("bt-rpc".equals(op)) {
            return handleRpc(context, request);
        }
        throw new RpcError("BAD_OP", "unknown bluetooth proxy operation");
    }

    private static JSONObject handleList(Context context) {
        List<BtPeerStore.Peer> peers = BtPeerStore.list(context);
        JSONArray rows = new JSONArray();
        for (BtPeerStore.Peer peer : peers) {
            JSONObject row = Json.obj();
            Json.put(row, "status", PeerStatus.effective("bt", peer.id, 0L));
            Json.put(row, "id", peer.id);
            Json.put(row, "name", peer.name);
            Json.put(row, "address", peer.address);
            Json.put(row, "clientId", peer.clientId);
            Json.put(row, "fingerprint", peer.fingerprint);
            Json.put(row, "created", peer.created);
            rows.put(row);
        }
        JSONObject response = Json.obj();
        Json.put(response, "ok", true);
        Json.put(response, "peers", rows);
        return response;
    }

    private static JSONObject handleStatus(Context context, JSONObject request) {
        String id = request.optString("peer", "");
        JSONObject out = Json.obj();
        Json.put(out, "ok", true);
        if (!id.matches("[a-z0-9-]{3,64}")) {
            Json.put(out, "status", PeerStatus.UNKNOWN);
            return out;
        }
        BtPeerStore.Peer peer = null;
        List<BtPeerStore.Peer> rows = BtPeerStore.list(context);
        for (int i = 0; i < rows.size(); i++) {
            if (id.equals(rows.get(i).id)) peer = rows.get(i);
        }
        if (peer == null) {
            Json.put(out, "status", PeerStatus.OFFLINE);
            return out;
        }
        byte[] key = BtPeerStore.key(context, id);
        if (key == null) {
            Json.put(out, "status", PeerStatus.OFFLINE);
            return out;
        }
        long timeout = request.optLong("timeout", 5000L);
        timeout = Math.max(1000L, Math.min(timeout, 8000L));
        JSONObject ping = Json.obj();
        Json.put(ping, "v", 1);
        Json.put(ping, "id", request.optString("id", "status"));
        Json.put(ping, "ts", System.currentTimeMillis());
        Json.put(ping, "op", "ping");
        try {
            JSONObject response = BluetoothClient.rpc(BluetoothAdapter.getDefaultAdapter(),
                    peer.address, key, peer.clientId, ping,
                    (int) timeout, (int) timeout);
            Json.put(out, "status", response.optBoolean("ok", false)
                    ? PeerStatus.ONLINE : PeerStatus.UNKNOWN);
        } catch (BluetoothClient.PairingException failure) {
            String code = failure.code == null ? "" : failure.code;
            Json.put(out, "status", "remote_offline".equals(code)
                    ? PeerStatus.OFFLINE : PeerStatus.UNKNOWN);
        } finally {
            Arrays.fill(key, (byte) 0);
        }
        return out;
    }

    private static JSONObject handleRevoke(Context context, JSONObject request)
            throws RpcError {
        String peerId = request.optString("peer", "");
        if (!peerId.matches("[a-z0-9-]{3,64}")) {
            throw new RpcError("BAD_REQUEST", "missing peer id");
        }
        JSONObject response = Json.obj();
        Json.put(response, "ok", true);
        Json.put(response, "revoked", BtPeerStore.revoke(context, peerId));
        return response;
    }

    private static JSONObject handleRpc(Context context, JSONObject request)
            throws RpcError {
        String peerId = request.optString("peer", "");
        if (!peerId.matches("[a-z0-9-]{3,64}")) {
            throw new RpcError("BAD_REQUEST", "missing peer id");
        }
        JSONObject inner = request.optJSONObject("req");
        if (inner == null) {
            throw new RpcError("BAD_REQUEST", "missing req object");
        }
        String innerOp = inner.optString("op", "");
        if (innerOp.startsWith("lan-") || innerOp.startsWith("bt-")) {
            throw new RpcError("FORBIDDEN", "proxy operations cannot be forwarded");
        }
        BtPeerStore.Peer peer = null;
        for (BtPeerStore.Peer candidate : BtPeerStore.list(context)) {
            if (peerId.equals(candidate.id)) {
                peer = candidate;
                break;
            }
        }
        if (peer == null) {
            throw new RpcError("NOT_FOUND", "unknown Bluetooth peer");
        }
        byte[] key = BtPeerStore.key(context, peerId);
        if (key == null) {
            throw new RpcError("BT_KEY_UNAVAILABLE", "could not load the Bluetooth peer key");
        }
        try {
            JSONObject response = BluetoothClient.rpc(
                    BluetoothAdapter.getDefaultAdapter(), peer.address, key, peer.clientId, inner);
            PeerStatus.record("bt", peerId, PeerStatus.ONLINE);
            return response;
        } catch (BluetoothClient.PairingException failure) {
            String code = failure.code == null ? "" : failure.code;
            noteRpcStatus(peerId, code);
            if (code.matches("[A-Z][A-Z0-9_]{1,31}")) {
                throw new RpcError(code, failure.getMessage());
            }
            if ("remote_offline".equals(code)) {
                throw new RpcError("BT_OFFLINE", "the Bluetooth peer is offline");
            }
            if ("bt_permission".equals(code)) {
                throw new RpcError("BT_PERMISSION", "bluetooth permission missing");
            }
            if ("remote_unauthorized".equals(code)) {
                throw new RpcError("BT_UNAUTHORIZED", "the peer rejected the stored key");
            }
            if ("rpc_timeout".equals(code) || "io_error".equals(code)) {
                throw new RpcError("BT_TIMEOUT", "the Bluetooth peer did not answer");
            }
            throw new RpcError("BT_ERROR", failure.getMessage());
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    private static void noteRpcStatus(String peerId, String code) {
        if ("remote_offline".equals(code)) {
            PeerStatus.record("bt", peerId, PeerStatus.OFFLINE);
            return;
        }
        if ("rpc_timeout".equals(code) || "io_error".equals(code)
                || "bad_frame".equals(code) || "bad_response".equals(code)
                || "response_mismatch".equals(code) || "encrypt_failed".equals(code)
                || "bt_off".equals(code) || "bt_permission".equals(code)
                || code.length() == 0) {
            PeerStatus.invalidate("bt", peerId);
            return;
        }
        PeerStatus.record("bt", peerId, PeerStatus.ONLINE);
    }
}
