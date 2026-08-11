package dev.openantiesp.paper.transition;

import java.util.function.IntPredicate;

/**
 * Keeps PacketEvents presentation IDs separate from boot-scoped dense NMS state IDs.
 *
 * <p>The IDs are intentionally not compared. AX may retain an upstream fake/presentation state
 * such as deepslate while native authority currently identifies diamond ore. Disclosure is sourced
 * from the captured presentation ID, while the predicate validates only the native source ID.</p>
 */
public final class PresentationNativeBoundary {
    private PresentationNativeBoundary() {
    }

    public static boolean validate(
            int presentationStateId,
            int nativeSourceStateId,
            IntPredicate nativeValidator) {
        if (presentationStateId < 0 || nativeSourceStateId < 0) {
            return false;
        }
        if (nativeValidator == null) {
            throw new NullPointerException("nativeValidator");
        }
        return nativeValidator.test(nativeSourceStateId);
    }
}
