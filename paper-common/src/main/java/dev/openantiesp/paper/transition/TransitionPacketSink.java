package dev.openantiesp.paper.transition;

import dev.openantiesp.paper.presentation.PaperBlockEntityPresentation;
import org.bukkit.entity.Player;

/**
 * Packet emission boundary for dynamic transitions.
 *
 * <p>Implementations must bypass the normal outgoing capture listener. Inputs have already been
 * sourced from the viewer's captured presentation and validated by {@link PacketTransitionGateway};
 * feeding them through that listener again would overwrite the upstream baseline with composed data.</p>
 */
public interface TransitionPacketSink {
    /** Rejects translated or otherwise unsupported client protocol endpoints. */
    void requireCompatible(Player player);

    /**
     * Enqueues exactly one commit operation onto this player's connection event loop.
     * Implementations must run the operation directly when already on that event loop.
     */
    void executeOnChannel(Player player, Runnable operation);

    /** Emits exactly one silent MULTI_BLOCK_CHANGE packet. */
    void sendBlockChangesSilently(Player player, SectionBlockDelta delta);

    /** Emits one silent block-entity packet after its block-state delta. */
    void sendBlockEntitySilently(Player player, PaperBlockEntityPresentation blockEntity);
}
