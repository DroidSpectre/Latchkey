package io.latchkey.bridge;

import android.app.Application;

public final class LatchkeyApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        EventLog.init(this);
        CrashLog.install(this);
    }
}
