package dev.openantiesp.paper.nativebridge;

import java.lang.reflect.InvocationTargetException;

/** Loads exactly one adapter without linking the other version's NMS classes. */
public final class NativeAdapterLoader {
    private NativeAdapterLoader() {
    }

    public static NativeAdapter load(String minecraftVersion) {
        String implementation = switch (minecraftVersion) {
            case "1.21.11" -> "dev.openantiesp.nms.v1_21_11.NativeAdapter_1_21_11";
            case "26.2" -> "dev.openantiesp.nms.v26_2.NativeAdapter_26_2";
            default -> throw new IllegalStateException(
                    "OpenAntiESP has no certified NMS adapter for Minecraft " + minecraftVersion);
        };

        try {
            Class<?> type = Class.forName(implementation, true, NativeAdapterLoader.class.getClassLoader());
            Object instance = type.getDeclaredConstructor().newInstance();
            return NativeAdapter.class.cast(instance);
        } catch (ClassNotFoundException | NoSuchMethodException | InstantiationException
                 | IllegalAccessException | InvocationTargetException exception) {
            throw new IllegalStateException("Unable to load native adapter " + implementation, exception);
        }
    }
}
