package com.updow134.ffsenslab;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;

public class GestureFallbackAccessibilityService extends AccessibilityService {

    private ShizukuShellService shizukuService;
    private boolean isBound = false;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            if (service instanceof ShizukuShellService.LocalBinder) {
                shizukuService = ((ShizukuShellService.LocalBinder) service).getService();
                isBound = true;
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            shizukuService = null;
            isBound = false;
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        bindService(
                new Intent(this, ShizukuShellService.class),
                connection,
                Context.BIND_AUTO_CREATE
        );
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || shizukuService == null) {
            return;
        }
        long now = SystemClock.elapsedRealtimeNanos();
        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_TOUCH_INTERACTION_START) {
            shizukuService.onExternalTouchPulse(500f, 0, now);
        } else if (type == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            float delta = Math.abs(event.getScrollDeltaY());
            if (delta > 0f) {
                shizukuService.onExternalTouchPulse(Math.max(120f, 500f - delta), 2, now);
            }
        } else if (type == AccessibilityEvent.TYPE_TOUCH_INTERACTION_END) {
            shizukuService.onExternalTouchPulse(320f, 1, now);
        }
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onDestroy() {
        if (isBound) {
            unbindService(connection);
            isBound = false;
        }
        super.onDestroy();
    }
}
