package com.miqat.scheduler;

import android.util.Log;

import org.drinkless.tdlib.JsonClient;
import org.json.JSONObject;

/**
 * Thin wrapper around TDLib's JSON interface.
 * One client id, one receiver thread, updates handed to the listener on a background thread.
 */
public final class Td {

    public interface Listener {
        void onUpdate(JSONObject update);
    }

    private static final String TAG = "miqat";

    private final int clientId;
    private final Listener listener;
    private volatile boolean running = true;

    public Td(Listener listener) {
        this.listener = listener;
        this.clientId = JsonClient.createClientId();
        Thread t = new Thread(this::loop, "miqat-tdlib");
        t.setDaemon(true);
        t.start();
    }

    private void loop() {
        while (running) {
            String raw;
            try {
                raw = JsonClient.receive(1.0);
            } catch (Throwable t) {
                Log.w(TAG, "receive failed: " + t.getClass().getSimpleName());
                continue;
            }
            if (raw == null || raw.isEmpty()) continue;
            try {
                listener.onUpdate(new JSONObject(raw));
            } catch (Throwable t) {
                Log.w(TAG, "bad update: " + t.getClass().getSimpleName());
            }
        }
    }

    public void send(String json) {
        try {
            JsonClient.send(clientId, json);
        } catch (Throwable t) {
            Log.w(TAG, "send failed: " + t.getClass().getSimpleName());
        }
    }

    public void send(JSONObject o) {
        send(o.toString());
    }

    public void stop() {
        running = false;
    }
}
