package dev.openantiesp.paper.presentation;

import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import com.github.retrooper.packetevents.util.Vector3i;

/** Deep-copied post-upstream block-entity presentation. */
public final class PaperBlockEntityPresentation {
    private final Vector3i position;
    private final int typeId;
    private final NBTCompound nbt;

    public PaperBlockEntityPresentation(Vector3i position, int typeId, NBTCompound nbt) {
        this.position = new Vector3i(position.getX(), position.getY(), position.getZ());
        if (typeId < 0) {
            throw new IllegalArgumentException("block entity type must be non-negative");
        }
        this.typeId = typeId;
        this.nbt = nbt == null ? null : nbt.copy();
    }

    public Vector3i position() {
        return new Vector3i(position.getX(), position.getY(), position.getZ());
    }

    public int typeId() {
        return typeId;
    }

    public NBTCompound nbt() {
        return nbt == null ? null : nbt.copy();
    }

    public PaperBlockEntityPresentation copy() {
        return new PaperBlockEntityPresentation(position, typeId, nbt);
    }
}
