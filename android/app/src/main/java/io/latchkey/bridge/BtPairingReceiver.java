package io.latchkey.bridge;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

/** Handles the Allow/Deny actions on a Bluetooth pairing notification. */
public final class BtPairingReceiver extends BroadcastReceiver {
    public static final String ACTION_ALLOW = "io.latchkey.bridge.BT_PAIR_ALLOW";
    public static final String ACTION_DENY = "io.latchkey.bridge.BT_PAIR_DENY";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!ACTION_ALLOW.equals(action) && !ACTION_DENY.equals(action)) return;
        String id = intent.getStringExtra(BluetoothPairing.EXTRA_ID);
        boolean allow = ACTION_ALLOW.equals(action);
        boolean handled = BluetoothPairing.respond(id, allow);
        if (handled) {
            Toast.makeText(context,
                    allow ? "Bluetooth pairing allowed" : "Bluetooth pairing denied",
                    Toast.LENGTH_SHORT).show();
        }
    }
}
