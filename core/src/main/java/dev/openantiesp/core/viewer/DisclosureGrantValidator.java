package dev.openantiesp.core.viewer;

/** Performs the live geometry/read-set portion of positive-proof validation. */
@FunctionalInterface
public interface DisclosureGrantValidator {
    boolean isGeometryCurrent(DisclosureGrant grant);
}
