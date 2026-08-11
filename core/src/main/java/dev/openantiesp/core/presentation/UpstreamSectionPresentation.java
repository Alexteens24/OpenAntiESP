package dev.openantiesp.core.presentation;

/** Complete captured upstream presentation for one protected section. */
public record UpstreamSectionPresentation(
        UpstreamSectionBaseline blocks,
        UpstreamBlockEntityState blockEntities,
        UpstreamLightState light
) {
    public UpstreamSectionPresentation {
        if (blocks == null || blockEntities == null || light == null) {
            throw new NullPointerException("section presentation components");
        }
    }

    /** Block presentation is the minimum disclosure source; BE/light may be independently unknown. */
    public boolean blocksKnown() {
        return blocks.known();
    }

    public long estimatedBytes() {
        return 24L + blocks.estimatedBytes() + blockEntities.estimatedBytes() + light.estimatedBytes();
    }
}
