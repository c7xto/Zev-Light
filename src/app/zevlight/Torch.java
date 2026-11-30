package app.zevlight;

import android.content.Context;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Handler;
import android.os.Looper;

/**
 * The phone's flashlight through CameraManager.setTorchMode (no permission needed).
 * Follows the torch's real state, so the quick-settings tile and other apps stay in sync.
 * Camera choice and callback approach follow AOSP's FlashlightControllerImpl (Apache-2.0).
 */
final class Torch {
    interface Listener { void torchChanged(); }

    private final CameraManager cameras;
    private final String cameraId;
    private final Listener listener;
    private boolean on, available;

    private final CameraManager.TorchCallback callback = new CameraManager.TorchCallback() {
        @Override public void onTorchModeChanged(String id, boolean enabled) {
            if (!id.equals(cameraId)) return;
            on = enabled;
            available = true;
            listener.torchChanged();
        }

        @Override public void onTorchModeUnavailable(String id) {
            if (!id.equals(cameraId)) return;
            on = false; // the camera app or a video call has the camera
            available = false;
            listener.torchChanged();
        }
    };

    Torch(Context ctx, Listener listener) {
        this.listener = listener;
        cameras = ctx.getSystemService(CameraManager.class);
        cameraId = findFlash(cameras);
        available = cameraId != null;
    }

    /** Starts following the torch state (the callback reports the current state at once). */
    void start() {
        if (cameraId != null) cameras.registerTorchCallback(callback, new Handler(Looper.getMainLooper()));
    }

    void stop() {
        if (cameraId != null) cameras.unregisterTorchCallback(callback);
    }

    boolean exists() { return cameraId != null; }
    boolean isAvailable() { return available; }
    boolean isOn() { return on; }

    /** Switches the torch; false if the phone refused (no flash, or the camera is in use). */
    boolean set(boolean wantOn) {
        if (cameraId == null) return false;
        try {
            cameras.setTorchMode(cameraId, wantOn);
            on = wantOn; // the callback confirms it a moment later
            return true;
        } catch (CameraAccessException | IllegalArgumentException e) {
            return false;
        }
    }

    /** The first back camera with a flash, else any camera with a flash, else null. */
    private static String findFlash(CameraManager cameras) {
        if (cameras == null) return null;
        String any = null;
        try {
            for (String id : cameras.getCameraIdList()) {
                CameraCharacteristics c = cameras.getCameraCharacteristics(id);
                if (!Boolean.TRUE.equals(c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE))) continue;
                Integer facing = c.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) return id;
                if (any == null) any = id;
            }
        } catch (CameraAccessException | RuntimeException e) {
            // No usable camera service: behave as "no torch".
        }
        return any;
    }
}
