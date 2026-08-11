package dev.openantiesp.paper.transition;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.manager.player.PlayerManager;
import com.github.retrooper.packetevents.netty.channel.ChannelHelper;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.world.blockentity.BlockEntityType;
import com.github.retrooper.packetevents.protocol.world.blockentity.BlockEntityTypes;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockEntityData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerMultiBlockChange;
import dev.openantiesp.core.spatial.BlockIndex;
import dev.openantiesp.paper.presentation.PaperBlockEntityPresentation;
import java.util.List;
import java.util.Objects;
import org.bukkit.entity.Player;

/**
 * PacketEvents 2.13 transition sink.
 *
 * <p>Every emission uses {@code sendPacketSilently}. This is intentional: transition packets are
 * composed output, not new upstream presentation, and must bypass the MONITOR capture boundary.
 * V1's canonical-zero light policy needs no light repair packet for reveal or hide transitions.</p>
 */
public final class PacketEventsTransitionSink implements TransitionPacketSink {
    static void closeConnection(Player player) {
        Objects.requireNonNull(player, "player");
        Object channel = PacketEvents.getAPI().getPlayerManager().getChannel(player);
        if (channel != null) {
            ChannelHelper.close(channel);
        }
    }

    @Override
    public void requireCompatible(Player player) {
        Objects.requireNonNull(player, "player");
        PlayerManager manager = PacketEvents.getAPI().getPlayerManager();
        ClientVersion client = manager.getClientVersion(player);
        ClientVersion server = PacketEvents.getAPI().getServerManager().getVersion().toClientVersion();
        if (client == null || client != server) {
            throw new IllegalStateException("dynamic transitions require the native server protocol");
        }
    }

    @Override
    public void executeOnChannel(Player player, Runnable operation) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(operation, "operation");
        PlayerManager manager = PacketEvents.getAPI().getPlayerManager();
        Object channel = manager.getChannel(player);
        if (channel == null || !ChannelHelper.isOpen(channel)) {
            throw new IllegalStateException("player connection channel is unavailable");
        }
        // PacketEvents' channel abstraction executes directly when already on the event loop and
        // otherwise schedules exactly one task. Every silent write in the operation is therefore a
        // real event-loop write, not an owner-thread task queued behind a concurrent mutation hook.
        ChannelHelper.runInEventLoop(channel, operation);
    }

    @Override
    public void sendBlockChangesSilently(Player player, SectionBlockDelta delta) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(delta, "delta");
        PlayerManager manager = PacketEvents.getAPI().getPlayerManager();
        ClientVersion client = manager.getClientVersion(player);
        ClientVersion server = PacketEvents.getAPI().getServerManager().getVersion().toClientVersion();
        if (client == null || client != server) {
            throw new IllegalStateException("dynamic transitions require the native server protocol");
        }

        List<BlockStateDelta> source = delta.blocks();
        WrapperPlayServerMultiBlockChange.EncodedBlock[] encoded =
                new WrapperPlayServerMultiBlockChange.EncodedBlock[source.size()];
        int baseX = Math.multiplyExact(delta.chunkX(), BlockIndex.SECTION_EDGE);
        int baseY = Math.multiplyExact(delta.sectionY(), BlockIndex.SECTION_EDGE);
        int baseZ = Math.multiplyExact(delta.chunkZ(), BlockIndex.SECTION_EDGE);
        for (int index = 0; index < source.size(); index++) {
            BlockStateDelta block = source.get(index);
            WrappedBlockState mapped = WrappedBlockState.getByGlobalId(client, block.stateId());
            if (mapped == null || mapped.getGlobalId() != block.stateId()) {
                throw new IllegalArgumentException(
                        "unmapped PacketEvents state ID " + block.stateId() + " for " + client);
            }
            int blockIndex = block.blockIndex();
            encoded[index] = new WrapperPlayServerMultiBlockChange.EncodedBlock(
                    block.stateId(),
                    Math.addExact(baseX, BlockIndex.x(blockIndex)),
                    Math.addExact(baseY, BlockIndex.y(blockIndex)),
                    Math.addExact(baseZ, BlockIndex.z(blockIndex)));
        }

        WrapperPlayServerMultiBlockChange packet = new WrapperPlayServerMultiBlockChange(
                new Vector3i(delta.chunkX(), delta.sectionY(), delta.chunkZ()),
                Boolean.FALSE,
                encoded);
        manager.sendPacketSilently(player, packet);
    }

    @Override
    public void sendBlockEntitySilently(Player player, PaperBlockEntityPresentation blockEntity) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(blockEntity, "blockEntity");
        PlayerManager manager = PacketEvents.getAPI().getPlayerManager();
        ClientVersion client = manager.getClientVersion(player);
        ClientVersion server = PacketEvents.getAPI().getServerManager().getVersion().toClientVersion();
        if (client == null || client != server) {
            throw new IllegalStateException("dynamic transitions require the native server protocol");
        }
        BlockEntityType type = BlockEntityTypes.getById(client, blockEntity.typeId());
        if (type == null || type.getId(client) != blockEntity.typeId()) {
            throw new IllegalArgumentException(
                    "unmapped PacketEvents block-entity type ID " + blockEntity.typeId() + " for " + client);
        }
        manager.sendPacketSilently(player, new WrapperPlayServerBlockEntityData(
                blockEntity.position(), type, blockEntity.nbt()));
    }
}
