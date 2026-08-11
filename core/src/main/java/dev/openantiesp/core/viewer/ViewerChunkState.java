package dev.openantiesp.core.viewer;

/** Fixed protected-section state for one chunk generation. */
public final class ViewerChunkState {
    private final long chunkKey;
    private final long generation;
    private final int minimumSectionY;
    private final ViewerSectionState[] sections;

    public ViewerChunkState(long chunkKey, long generation, int minimumSectionY, int sectionCount) {
        if (generation < 0) {
            throw new IllegalArgumentException("chunk generation must be non-negative");
        }
        if (sectionCount <= 0) {
            throw new IllegalArgumentException("sectionCount must be positive");
        }
        Math.addExact(minimumSectionY, sectionCount - 1);
        this.chunkKey = chunkKey;
        this.generation = generation;
        this.minimumSectionY = minimumSectionY;
        this.sections = new ViewerSectionState[sectionCount];
        for (int index = 0; index < sectionCount; index++) {
            sections[index] = new ViewerSectionState(minimumSectionY + index);
        }
    }

    public long chunkKey() {
        return chunkKey;
    }

    public long generation() {
        return generation;
    }

    public int minimumSectionY() {
        return minimumSectionY;
    }

    public int sectionCount() {
        return sections.length;
    }

    public ViewerSectionState section(int sectionY) {
        int index = sectionY - minimumSectionY;
        if (index < 0 || index >= sections.length) {
            throw new IndexOutOfBoundsException("section Y outside protected range: " + sectionY);
        }
        return sections[index];
    }

    public void revokeDesired() {
        for (ViewerSectionState section : sections) {
            section.revokeDesired();
        }
    }

    public boolean hasAnyDeliveredDisclosure() {
        for (ViewerSectionState section : sections) {
            if (section.delivered().hasAnyDisclosed()) {
                return true;
            }
        }
        return false;
    }
}
