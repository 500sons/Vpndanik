package org.amnezia.awg;

import androidx.annotation.Keep;
import androidx.annotation.Nullable;

/** Связка с libwg-go.so. Имена класса и методов менять нельзя: на них завязан jni.c. */
@Keep
public final class GoBackend {
    static {
        System.loadLibrary("wg-go");
    }

    private GoBackend() {
    }

    /** Задаёт, кто защищает сокеты следующих туннелей. Нужно вызвать до {@link #awgTurnOn}. */
    public static native void awgSetProtector(@Nullable SocketProtector protector);

    /** Забирает владение tunFd. Возвращает номер туннеля или отрицательное число при ошибке. */
    public static native int awgTurnOn(String ifName, int tunFd, String settings);

    public static native void awgTurnOff(int handle);

    /** Открывает новый UDP-порт и начинает новое рукопожатие, не трогая интерфейс. Возвращает 0 при успехе. */
    public static native int awgReconnect(int handle);

    @Nullable
    public static native String awgGetConfig(int handle);

    @Nullable
    public static native String awgVersion();
}
