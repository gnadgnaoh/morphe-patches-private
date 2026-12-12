package app.morphe.extension.youtube.patches.ads;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import app.morphe.extension.shared.Logger;

/**
 * Requests YouTube as Android Automotive, which YouTube serves without ads.
 * The guide request keeps the real name, so the guide menu lists what the device supports.
 */
@SuppressWarnings("unused")
public final class HideAdsPatch {
    private static final String AUTOMOTIVE = "Android Automotive";

    private static final Supplier<List<Object>> NO_AD_SLOTS = Collections::emptyList;

    private static volatile String realOsName;

    private static final ThreadLocal<Object> request = new ThreadLocal<>();

    private static volatile Field osNameField;

    /**
     * Name of the guide request class. The patch replaces the returned value.
     */
    private static String guideRequestClass() {
        return "";
    }

    /**
     * Name of the operating system name field of the client info. The patch replaces the returned value.
     */
    private static String osNameField() {
        return "";
    }

    /**
     * Injection point. Answers an ad opportunity with no ad slots.
     */
    public static Supplier<List<Object>> noAdSlots() {
        return NO_AD_SLOTS;
    }

    /**
     * Injection point. Replaces the operating system name the client info is built with.
     */
    public static String spoofOsName(String osName) {
        realOsName = osName;
        return AUTOMOTIVE;
    }

    /**
     * Injection point. The request whose context is being built.
     */
    public static void setRequest(Object currentRequest) {
        request.set(currentRequest);
    }

    /**
     * Injection point. The client info of the context of the request set before.
     */
    public static void setContextClientInfo(Object clientInfo) {
        Object currentRequest = request.get();
        request.remove();
        String real = realOsName;
        if (clientInfo == null || currentRequest == null || real == null) return;
        if (!currentRequest.getClass().getName().equals(guideRequestClass())) return;

        try {
            Field field = osNameField;
            if (field == null) {
                field = clientInfo.getClass().getDeclaredField(osNameField());
                field.setAccessible(true);
                osNameField = field;
            }
            if (Objects.equals(field.get(clientInfo), AUTOMOTIVE)) {
                field.set(clientInfo, real);
            }
        } catch (Exception ex) {
            Logger.printException(() -> "setContextClientInfo failure", ex);
        }
    }
}
