package app.morphe.extension.googlephotos.patches;

import android.os.Build;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * Ported from the Xessex module: Google Photos treats the phone as a 2016 Pixel (Pixel XL),
 * whose device tier (NEXUS_PRELOAD) has unlimited storage.
 */
@SuppressWarnings("unused")
public final class SpoofFeaturesPatch {
    private static final String NEXUS_PRELOAD = "com.google.android.apps.photos.NEXUS_PRELOAD";

    private static Object firstPixelTier;

    /**
     * Injection point: the constructor of the Application, before any code of the app runs.
     */
    public static void spoofBuild() {
        setBuildField("BRAND", "google");
        setBuildField("MANUFACTURER", "Google");
        setBuildField("DEVICE", "marlin");
        setBuildField("PRODUCT", "marlin");
        setBuildField("MODEL", "Pixel XL");
        setBuildField("FINGERPRINT", "google/marlin/marlin:10/QP1A.191005.007.A3/5972272:user/release-keys");
    }

    private static void setBuildField(String name, String value) {
        try {
            Field field = Build.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(null, value);
        } catch (Exception ignored) {
        }
    }

    /**
     * Injection point: the supplier of the device tier.
     *
     * @return The first Pixel tier when the supplier is the one of the device tier, else null.
     */
    public static Object getDeviceTier(Object supplier, Class<?> ownerClass, Class<?> tierClass) {
        try {
            if (!holdsOwner(supplier, ownerClass)) return null;
            if (firstPixelTier == null) firstPixelTier = findFirstPixelTier(tierClass);
            return firstPixelTier;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static boolean holdsOwner(Object supplier, Class<?> ownerClass) throws IllegalAccessException {
        for (Field field : supplier.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) || field.getType() != Object.class) continue;
            field.setAccessible(true);
            if (ownerClass.isInstance(field.get(supplier))) return true;
        }
        return false;
    }

    private static Object findFirstPixelTier(Class<?> tierClass) throws IllegalAccessException {
        Object[] tiers = tierClass.getEnumConstants();
        if (tiers == null) return null;
        for (Field field : tierClass.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) || field.getType() != String.class) continue;
            field.setAccessible(true);
            for (Object tier : tiers) {
                if (NEXUS_PRELOAD.equals(field.get(tier))) return tier;
            }
        }
        return null;
    }
}
