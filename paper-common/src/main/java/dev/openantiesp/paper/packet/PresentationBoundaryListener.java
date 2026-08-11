package dev.openantiesp.paper.packet;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.protocol.world.chunk.BaseChunk;
import com.github.retrooper.packetevents.protocol.world.chunk.Column;
import com.github.retrooper.packetevents.protocol.world.chunk.LightData;
import com.github.retrooper.packetevents.protocol.world.chunk.TileEntity;
import com.github.retrooper.packetevents.protocol.world.chunk.impl.v_1_18.Chunk_v1_18;
import com.github.retrooper.packetevents.protocol.world.chunk.palette.DataPalette;
import com.github.retrooper.packetevents.protocol.world.chunk.palette.PaletteType;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockAction;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockBreakAnimation;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockEntityData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChunkData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEffect;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerExplosion;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerMultiBlockChange;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerOpenSignEditor;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerUnloadChunk;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerUpdateLight;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerNBTQueryResponse;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientGenerateStructure;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPickItemFromBlock;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerBlockPlacement;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerDigging;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientQueryBlockNBT;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientSetStructureBlock;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientSetTestBlock;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientTestInstanceBlockAction;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientUpdateCommandBlock;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientUpdateJigsawBlock;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientUpdateSign;
import dev.openantiesp.core.presentation.LayeredReplacementStrategy;
import dev.openantiesp.core.presentation.UpstreamBlockEntityState;
import dev.openantiesp.core.presentation.UpstreamLightState;
import dev.openantiesp.core.presentation.UpstreamSectionBaseline;
import dev.openantiesp.core.presentation.UpstreamSectionPresentation;
import dev.openantiesp.core.spatial.BlockIndex;
import dev.openantiesp.core.spatial.CellIndex;
import dev.openantiesp.core.spatial.CoordinatePacker;
import dev.openantiesp.paper.config.ProtectionSettings;
import dev.openantiesp.paper.diagnostics.PacketMetrics;
import dev.openantiesp.paper.presentation.PaperBlockEntityPresentation;
import dev.openantiesp.paper.viewer.ViewerRegistry;
import dev.openantiesp.paper.viewer.ViewerSession;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * The final supported PacketEvents presentation boundary. It captures the
 * post-Paper upstream presentation and composes a fail-closed client view in a
 * single MONITOR callback.
 */
public final class PresentationBoundaryListener extends PacketListenerAbstract {
    private static final String DISCONNECT_REASON =
            "OpenAntiESP could not safely compose world data. Please reconnect.";

    private final Plugin plugin;
    private final ViewerRegistry viewers;
    private final PacketMetrics metrics;
    private final PacketSecurityHooks securityHooks;

    public PresentationBoundaryListener(
            Plugin plugin,
            ViewerRegistry viewers,
            PacketMetrics metrics,
            PacketSecurityHooks securityHooks) {
        super(PacketListenerPriority.MONITOR);
        this.plugin = java.util.Objects.requireNonNull(plugin, "plugin");
        this.viewers = java.util.Objects.requireNonNull(viewers, "viewers");
        this.metrics = java.util.Objects.requireNonNull(metrics, "metrics");
        this.securityHooks = java.util.Objects.requireNonNull(securityHooks, "securityHooks");
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.isCancelled()) {
            return;
        }
        Player player = event.getPlayer();
        if (player == null) {
            return;
        }
        Optional<ViewerSession> found = viewers.session(player.getUniqueId());
        if (found.isEmpty()) {
            return;
        }
        ViewerSession session = found.get();

        try {
            requireNativeProtocol(event);
            dispatch(event, session);
        } catch (RuntimeException failure) {
            failClosed(event, player, failure);
        }
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.isCancelled()) {
            return;
        }
        Player player = event.getPlayer();
        if (player == null) {
            return;
        }
        Optional<ViewerSession> found = viewers.session(player.getUniqueId());
        if (found.isEmpty()) {
            return;
        }
        try {
            requireNativeProtocol(event.getUser().getClientVersion(), event.getServerVersion().toClientVersion());
            guardInbound(event, found.get());
        } catch (RuntimeException failure) {
            event.setCancelled(true);
            metrics.fatalPacketFailures.increment();
            plugin.getLogger().severe("Fail-closed inbound packet for " + player.getName() + ": "
                    + failure.getClass().getSimpleName() + ": " + failure.getMessage());
            plugin.getServer().getScheduler().runTask(plugin,
                    () -> player.kick(Component.text(DISCONNECT_REASON)));
        }
    }

    private void guardInbound(PacketReceiveEvent event, ViewerSession session) {
        PacketTypeCommon type = event.getPacketType();
        Vector3i position = null;
        if (type == PacketType.Play.Client.PLAYER_DIGGING) {
            WrapperPlayClientPlayerDigging wrapper = new WrapperPlayClientPlayerDigging(event);
            DiggingAction action = wrapper.getAction();
            if (isBlockDiggingAction(action)) {
                position = wrapper.getBlockPosition();
            }
            // DROP_ITEM(_STACK), RELEASE_USE_ITEM, SWAP_ITEM_WITH_OFFHAND and
            // STAB carry a protocol placeholder position. Treating that value
            // as a world coordinate would cancel ordinary gameplay at 0,0,0
            // and create a bogus visibility oracle.
        } else if (type == PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT) {
            position = new WrapperPlayClientPlayerBlockPlacement(event).getBlockPosition();
        } else if (type == PacketType.Play.Client.PICK_ITEM_FROM_BLOCK) {
            position = new WrapperPlayClientPickItemFromBlock(event).getBlockPos();
        } else if (type == PacketType.Play.Client.QUERY_BLOCK_NBT) {
            WrapperPlayClientQueryBlockNBT wrapper = new WrapperPlayClientQueryBlockNBT(event);
            position = wrapper.getBlockPosition();
            if (session.protection().protectsY(position.getY())
                    && !securityHooks.hasCurrentDisclosure(session, position)) {
                session.denyNbtTransaction(wrapper.getTransactionId());
            } else {
                session.allowNbtTransaction(wrapper.getTransactionId());
            }
        } else if (type == PacketType.Play.Client.UPDATE_SIGN) {
            position = new WrapperPlayClientUpdateSign(event).getBlockPosition();
        } else if (type == PacketType.Play.Client.UPDATE_COMMAND_BLOCK) {
            position = new WrapperPlayClientUpdateCommandBlock(event).getPosition();
        } else if (type == PacketType.Play.Client.UPDATE_JIGSAW_BLOCK) {
            position = new WrapperPlayClientUpdateJigsawBlock(event).getPosition();
        } else if (type == PacketType.Play.Client.UPDATE_STRUCTURE_BLOCK) {
            position = new WrapperPlayClientSetStructureBlock(event).getPosition();
        } else if (type == PacketType.Play.Client.GENERATE_STRUCTURE) {
            position = new WrapperPlayClientGenerateStructure(event).getBlockPosition();
        } else if (type == PacketType.Play.Client.SET_TEST_BLOCK) {
            position = new WrapperPlayClientSetTestBlock(event).getPosition();
        } else if (type == PacketType.Play.Client.TEST_INSTANCE_BLOCK_ACTION) {
            position = new WrapperPlayClientTestInstanceBlockAction(event).getPosition();
        } else if (type == PacketType.Play.Client.DEBUG_SUBSCRIPTION_REQUEST) {
            event.setCancelled(true);
            metrics.activityPacketsSuppressed.increment();
            return;
        }
        if (position != null
                && session.protection().protectsY(position.getY())
                && !securityHooks.hasCurrentDisclosure(session, position)) {
            // Interaction is never visibility proof. The client may retry after
            // a precise proof has been installed and delivered.
            event.setCancelled(true);
            metrics.activityPacketsSuppressed.increment();
            securityHooks.requestPreciseVisibility(
                    session.state().viewerId(), session, position);
        }
    }

    private void dispatch(PacketSendEvent event, ViewerSession session) {
        PacketTypeCommon type = event.getPacketType();
        if (type == PacketType.Play.Server.CHUNK_DATA) {
            rewriteChunk(event, session);
        } else if (type == PacketType.Play.Server.BLOCK_CHANGE) {
            rewriteBlockChange(event, session);
        } else if (type == PacketType.Play.Server.MULTI_BLOCK_CHANGE) {
            rewriteMultiBlockChange(event, session);
        } else if (type == PacketType.Play.Server.BLOCK_ENTITY_DATA) {
            suppressBlockEntity(event, session);
        } else if (type == PacketType.Play.Server.UPDATE_LIGHT) {
            rewriteLight(event, session);
        } else if (type == PacketType.Play.Server.UNLOAD_CHUNK) {
            unloadChunk(event, session);
        } else if (type == PacketType.Play.Server.BLOCK_ACTION) {
            cancelIfUndisclosed(event, session,
                    new WrapperPlayServerBlockAction(event).getBlockPosition());
        } else if (type == PacketType.Play.Server.BLOCK_BREAK_ANIMATION) {
            cancelIfUndisclosed(event, session,
                    new WrapperPlayServerBlockBreakAnimation(event).getBlockPosition());
        } else if (type == PacketType.Play.Server.EFFECT) {
            cancelIfUndisclosed(event, session,
                    new WrapperPlayServerEffect(event).getPosition());
        } else if (type == PacketType.Play.Server.OPEN_SIGN_EDITOR) {
            cancelIfUndisclosed(event, session,
                    new WrapperPlayServerOpenSignEditor(event).getPosition());
        } else if (type == PacketType.Play.Server.EXPLOSION) {
            suppressUndergroundExplosion(event, session);
        } else if (type == PacketType.Play.Server.NBT_QUERY_RESPONSE) {
            WrapperPlayServerNBTQueryResponse wrapper = new WrapperPlayServerNBTQueryResponse(event);
            if (session.consumeDeniedNbtTransaction(wrapper.getTransactionId())) {
                event.setCancelled(true);
                metrics.blockEntitiesSuppressed.increment();
            }
        } else if (type == PacketType.Play.Server.DEBUG_BLOCK_VALUE
                || type == PacketType.Play.Server.DEBUG_CHUNK_VALUE
                || type == PacketType.Play.Server.DEBUG_ENTITY_VALUE
                || type == PacketType.Play.Server.DEBUG_EVENT
                || type == PacketType.Play.Server.DEBUG_SAMPLE
                || type == PacketType.Play.Server.GAME_TEST_HIGHLIGHT_POS
                || type == PacketType.Play.Server.TEST_INSTANCE_BLOCK_STATUS) {
            event.setCancelled(true);
            metrics.activityPacketsSuppressed.increment();
        }
    }

    static boolean isBlockDiggingAction(DiggingAction action) {
        return action == DiggingAction.START_DIGGING
                || action == DiggingAction.CANCELLED_DIGGING
                || action == DiggingAction.FINISHED_DIGGING;
    }

    private void rewriteChunk(PacketSendEvent event, ViewerSession session) {
        long started = System.nanoTime();
        metrics.chunksSeen.increment();
        WrapperPlayServerChunkData wrapper = new WrapperPlayServerChunkData(event);
        Column upstream = wrapper.getColumn();
        if (upstream == null) {
            throw new IllegalArgumentException("chunk wrapper produced no column");
        }
        ProtectionSettings protection = session.protection();
        securityHooks.beforeChunkPresentation(session, upstream.getX(), upstream.getZ());
        ClientVersion clientVersion = event.getUser().getClientVersion();
        int belowId = replacementState(clientVersion, protection.belowZeroReplacement()).getGlobalId();
        int aboveId = replacementState(clientVersion, protection.aboveZeroReplacement()).getGlobalId();
        LayeredReplacementStrategy replacement = new LayeredReplacementStrategy(0, belowId, aboveId);

        BaseChunk[] upstreamChunks = upstream.getChunks();
        BaseChunk[] composedChunks = upstreamChunks.clone();
        int worldMinSection = Math.floorDiv(session.worldMinY(), 16);
        long chunkKey = CoordinatePacker.chunkKey(upstream.getX(), upstream.getZ());
        session.clearChunkPresentation(chunkKey);
        long clientChunkGeneration = session.nextChunkGeneration();
        session.state().loadChunk(
                chunkKey,
                clientChunkGeneration,
                protection.firstProtectedSectionY(),
                protection.protectedSectionCount());

        for (int sectionY = protection.firstProtectedSectionY();
             sectionY < protection.firstProtectedSectionY() + protection.protectedSectionCount();
             sectionY++) {
            int arrayIndex = sectionY - worldMinSection;
            if (arrayIndex < 0 || arrayIndex >= upstreamChunks.length || upstreamChunks[arrayIndex] == null) {
                throw new IllegalArgumentException("protected section missing from initial chunk: " + sectionY);
            }
            BaseChunk upstreamSection = upstreamChunks[arrayIndex];
            int[] upstreamStates = captureStates(upstreamSection);
            UpstreamSectionBaseline baseline = UpstreamSectionBaseline.capture(
                    sectionY, upstreamStates, replacement);
            UpstreamSectionPresentation presentation = new UpstreamSectionPresentation(
                    baseline, UpstreamBlockEntityState.unknown(), UpstreamLightState.unknown());
            if (!session.state().presentationStore().put(chunkKey, presentation)) {
                throw new IllegalStateException("per-viewer presentation cache limit exceeded");
            }
            composedChunks[arrayIndex] = fakeSection(
                    clientVersion, (Chunk_v1_18) upstreamSection, replacement.replacementStateId(sectionY * 16));
            metrics.sectionsHidden.increment();
        }

        captureBlockEntities(session, chunkKey, upstream, protection);
        TileEntity[] visibleTileEntities = filterTileEntities(upstream.getTileEntities(), protection);
        Map<com.github.retrooper.packetevents.protocol.world.chunk.HeightmapType, long[]> heightmaps =
                HeightmapSanitizer.clamp(
                        upstream.getHeightmaps(), session.worldMinY(), session.worldMaxY(), protection.maxY());
        Column composed = new Column(
                upstream.getX(), upstream.getZ(), upstream.isFullChunk(),
                composedChunks, visibleTileEntities, heightmaps);
        LightData light = CanonicalLightMasker.mask(
                wrapper.getLightData(), protection, session.worldMinY(), session.worldMaxY());
        wrapper.setColumn(composed);
        wrapper.setLightData(light);
        event.markForReEncode(true);
        metrics.chunksRewritten.increment();
        metrics.chunkRewriteTimeNanos.add(System.nanoTime() - started);
        securityHooks.chunkPresented(
                session.state().viewerId(),
                session,
                upstream.getX(),
                upstream.getZ(),
                clientChunkGeneration);
    }

    private void rewriteBlockChange(PacketSendEvent event, ViewerSession session) {
        WrapperPlayServerBlockChange wrapper = new WrapperPlayServerBlockChange(event);
        Vector3i position = wrapper.getBlockPosition();
        boolean clientHadUpstream = wasDelivered(session, position);
        securityHooks.beforeBlockMutation(
                session, position.getX(), position.getY(), position.getZ());
        if (!session.protection().protectsY(position.getY())) {
            return;
        }
        int upstreamStateId = wrapper.getBlockId();
        captureIncremental(session, position, upstreamStateId);
        long chunkKey = CoordinatePacker.chunkKey(
                Math.floorDiv(position.getX(), 16), Math.floorDiv(position.getZ(), 16));
        session.removeBlockEntity(chunkKey, position.getX(), position.getY(), position.getZ());
        WrappedBlockState fake = replacementState(
                event.getUser().getClientVersion(), position.getY() < 0
                        ? session.protection().belowZeroReplacement()
                        : session.protection().aboveZeroReplacement());
        wrapper.setBlockState(fake);
        commitHidden(session, position);
        if (!clientHadUpstream) {
            // The client already has the deterministic replacement. Do not leak
            // the coordinate or timing of a hidden server mutation.
            event.setCancelled(true);
            metrics.blockUpdatesSuppressed.increment();
            return;
        }
        event.markForReEncode(true);
        metrics.blockUpdatesSuppressed.increment();
    }

    private void rewriteMultiBlockChange(PacketSendEvent event, ViewerSession session) {
        WrapperPlayServerMultiBlockChange wrapper = new WrapperPlayServerMultiBlockChange(event);
        Vector3i sectionPosition = wrapper.getChunkPosition();
        securityHooks.beforeSectionMutation(
                session,
                sectionPosition.getX(),
                sectionPosition.getY(),
                sectionPosition.getZ());
        WrappedBlockState below = replacementState(
                event.getUser().getClientVersion(), session.protection().belowZeroReplacement());
        WrappedBlockState above = replacementState(
                event.getUser().getClientVersion(), session.protection().aboveZeroReplacement());
        int suppressed = 0;
        List<WrapperPlayServerMultiBlockChange.EncodedBlock> composed = new ArrayList<>();
        for (WrapperPlayServerMultiBlockChange.EncodedBlock block : wrapper.getBlocks()) {
            Vector3i position = new Vector3i(block.getX(), block.getY(), block.getZ());
            boolean clientHadUpstream = wasDelivered(session, position);
            if (!session.protection().protectsY(position.getY())) {
                composed.add(block);
                continue;
            }
            captureIncremental(session, position, block.getBlockId());
            long chunkKey = CoordinatePacker.chunkKey(
                    Math.floorDiv(position.getX(), 16), Math.floorDiv(position.getZ(), 16));
            session.removeBlockEntity(chunkKey, position.getX(), position.getY(), position.getZ());
            block.setBlockState(position.getY() < 0 ? below : above);
            commitHidden(session, position);
            suppressed++;
            if (clientHadUpstream) {
                composed.add(block);
            }
        }
        if (suppressed != 0) {
            if (composed.isEmpty()) {
                event.setCancelled(true);
            } else {
                wrapper.setBlocks(composed.toArray(WrapperPlayServerMultiBlockChange.EncodedBlock[]::new));
            }
            event.markForReEncode(true);
            metrics.blockUpdatesSuppressed.add(suppressed);
        }
    }

    private void suppressBlockEntity(PacketSendEvent event, ViewerSession session) {
        WrapperPlayServerBlockEntityData wrapper = new WrapperPlayServerBlockEntityData(event);
        Vector3i position = wrapper.getPosition();
        if (session.protection().protectsY(position.getY())) {
            com.github.retrooper.packetevents.protocol.world.blockentity.BlockEntityType type =
                    wrapper.getBlockEntityType();
            if (type == null) {
                throw new IllegalArgumentException("block-entity packet has no registered type");
            }
            long chunkKey = CoordinatePacker.chunkKey(
                    Math.floorDiv(position.getX(), 16), Math.floorDiv(position.getZ(), 16));
            if (!session.putBlockEntity(chunkKey, new PaperBlockEntityPresentation(
                    position, type.getId(event.getUser().getClientVersion()), wrapper.getNBT()))) {
                throw new IllegalStateException("per-viewer block-entity presentation limit exceeded");
            }
            if (!securityHooks.hasCurrentDisclosure(session, position)) {
                event.setCancelled(true);
                metrics.blockEntitiesSuppressed.increment();
            }
        }
    }

    private void rewriteLight(PacketSendEvent event, ViewerSession session) {
        WrapperPlayServerUpdateLight wrapper = new WrapperPlayServerUpdateLight(event);
        wrapper.setLightData(CanonicalLightMasker.mask(
                wrapper.getLightData(), session.protection(), session.worldMinY(), session.worldMaxY()));
        event.markForReEncode(true);
        metrics.lightPacketsRewritten.increment();
    }

    private void unloadChunk(PacketSendEvent event, ViewerSession session) {
        WrapperPlayServerUnloadChunk wrapper = new WrapperPlayServerUnloadChunk(event);
        long chunkKey = CoordinatePacker.chunkKey(wrapper.getChunkX(), wrapper.getChunkZ());
        securityHooks.chunkForgotten(session.state().viewerId(), session, chunkKey);
        session.state().unloadChunk(chunkKey);
        session.clearChunkPresentation(chunkKey);
    }

    private void cancelIfUndisclosed(PacketSendEvent event, ViewerSession session, Vector3i position) {
        if (session.protection().protectsY(position.getY())
                && !securityHooks.hasCurrentDisclosure(session, position)) {
            event.setCancelled(true);
            metrics.activityPacketsSuppressed.increment();
        }
    }

    private void suppressUndergroundExplosion(PacketSendEvent event, ViewerSession session) {
        WrapperPlayServerExplosion wrapper = new WrapperPlayServerExplosion(event);
        Vector3d position = wrapper.getPosition();
        double radius = Math.max(0.0, wrapper.getStrength() * 2.0);
        if (position.getY() + radius >= session.protection().minY()
                && position.getY() - radius < session.protection().maxY()) {
            // The 1.21.11+ payload carries block-count/particle activity without
            // sufficient per-block coordinates to sanitize exactly.
            event.setCancelled(true);
            metrics.activityPacketsSuppressed.increment();
        }
    }

    private void captureIncremental(ViewerSession session, Vector3i position, int upstreamStateId) {
        long chunkKey = CoordinatePacker.chunkKey(
                Math.floorDiv(position.getX(), 16), Math.floorDiv(position.getZ(), 16));
        int sectionY = Math.floorDiv(position.getY(), 16);
        Optional<UpstreamSectionPresentation> existing =
                session.state().presentationStore().get(chunkKey, sectionY);
        if (existing.isEmpty() || !existing.get().blocksKnown()) {
            return;
        }
        UpstreamSectionPresentation previous = existing.get();
        UpstreamSectionPresentation updated = new UpstreamSectionPresentation(
                previous.blocks().withState(
                        BlockIndex.fromWorld(position.getX(), position.getY(), position.getZ()), upstreamStateId),
                previous.blockEntities(), previous.light());
        if (!session.state().presentationStore().put(chunkKey, updated)) {
            throw new IllegalStateException("presentation cache cannot retain an incremental update");
        }
    }

    private static void commitHidden(ViewerSession session, Vector3i position) {
        long chunkKey = CoordinatePacker.chunkKey(
                Math.floorDiv(position.getX(), 16), Math.floorDiv(position.getZ(), 16));
        session.state().chunk(chunkKey).ifPresent(chunk -> {
            int sectionY = Math.floorDiv(position.getY(), 16);
            int blockIndex = BlockIndex.fromWorld(position.getX(), position.getY(), position.getZ());
            int cell = CellIndex.fromBlockIndex(blockIndex);
            long bit = 1L << CellIndex.blockBit(blockIndex);
            chunk.section(sectionY).delivered().commitHide(cell, bit);
        });
    }

    private static boolean wasDelivered(ViewerSession session, Vector3i position) {
        long chunkKey = CoordinatePacker.chunkKey(
                Math.floorDiv(position.getX(), 16), Math.floorDiv(position.getZ(), 16));
        Optional<dev.openantiesp.core.viewer.ViewerChunkState> chunk = session.state().chunk(chunkKey);
        if (chunk.isEmpty()) {
            return false;
        }
        try {
            int sectionY = Math.floorDiv(position.getY(), 16);
            int blockIndex = BlockIndex.fromWorld(position.getX(), position.getY(), position.getZ());
            int cell = CellIndex.fromBlockIndex(blockIndex);
            long bit = 1L << CellIndex.blockBit(blockIndex);
            return (chunk.get().section(sectionY).delivered().disclosedMask(cell) & bit) != 0L;
        } catch (IndexOutOfBoundsException outsideProtection) {
            return false;
        }
    }

    private static int[] captureStates(BaseChunk section) {
        int[] states = new int[BlockIndex.BLOCK_COUNT];
        for (int localY = 0; localY < 16; localY++) {
            for (int localZ = 0; localZ < 16; localZ++) {
                for (int localX = 0; localX < 16; localX++) {
                    states[BlockIndex.unchecked(localX, localY, localZ)] =
                            section.getBlockId(localX, localY, localZ);
                }
            }
        }
        return states;
    }

    private static BaseChunk fakeSection(ClientVersion version, Chunk_v1_18 upstream, int fakeStateId) {
        DataPalette blocks = PaletteType.CHUNK.create();
        for (int localY = 0; localY < 16; localY++) {
            for (int localZ = 0; localZ < 16; localZ++) {
                for (int localX = 0; localX < 16; localX++) {
                    blocks.set(localX, localY, localZ, fakeStateId);
                }
            }
        }
        return new Chunk_v1_18(version, BlockIndex.BLOCK_COUNT, 0, blocks, upstream.getBiomeData());
    }

    private static TileEntity[] filterTileEntities(TileEntity[] upstream, ProtectionSettings protection) {
        if (upstream == null || upstream.length == 0) {
            return new TileEntity[0];
        }
        List<TileEntity> visible = new ArrayList<>(upstream.length);
        for (TileEntity tileEntity : upstream) {
            if (!protection.protectsY(tileEntity.getY())) {
                visible.add(tileEntity);
            }
        }
        return visible.toArray(TileEntity[]::new);
    }

    private static void captureBlockEntities(
            ViewerSession session,
            long chunkKey,
            Column upstream,
            ProtectionSettings protection
    ) {
        TileEntity[] tileEntities = upstream.getTileEntities();
        if (tileEntities == null) {
            return;
        }
        int chunkBaseX = Math.multiplyExact(upstream.getX(), 16);
        int chunkBaseZ = Math.multiplyExact(upstream.getZ(), 16);
        for (TileEntity tileEntity : tileEntities) {
            if (!protection.protectsY(tileEntity.getY())) {
                continue;
            }
            Vector3i position = new Vector3i(
                    chunkBaseX + tileEntity.getX(), tileEntity.getY(), chunkBaseZ + tileEntity.getZ());
            if (!session.putBlockEntity(chunkKey, new PaperBlockEntityPresentation(
                    position, tileEntity.getType(), tileEntity.getNBT()))) {
                throw new IllegalStateException("per-viewer block-entity presentation limit exceeded");
            }
        }
    }

    private static WrappedBlockState replacementState(ClientVersion version, String configuredName) {
        String namespaced = configuredName.indexOf(':') >= 0
                ? configuredName.toLowerCase(java.util.Locale.ROOT)
                : "minecraft:" + configuredName.toLowerCase(java.util.Locale.ROOT);
        WrappedBlockState state = WrappedBlockState.getByString(version, namespaced);
        if (state == null || state.getGlobalId() < 0) {
            throw new IllegalArgumentException("PacketEvents has no replacement state " + namespaced
                    + " for client " + version);
        }
        return state;
    }

    private static void requireNativeProtocol(PacketSendEvent event) {
        requireNativeProtocol(event.getUser().getClientVersion(), event.getServerVersion().toClientVersion());
    }

    private static void requireNativeProtocol(ClientVersion client, ClientVersion server) {
        if (client != server) {
            throw new IllegalStateException("translated client protocol is outside the V1 security boundary");
        }
    }

    private void failClosed(PacketSendEvent event, Player player, RuntimeException failure) {
        event.setCancelled(true);
        metrics.fatalPacketFailures.increment();
        plugin.getLogger().severe("Fail-closed packet composition for " + player.getName() + ": "
                + failure.getClass().getSimpleName() + ": " + failure.getMessage());
        plugin.getServer().getScheduler().runTask(plugin,
                () -> player.kick(Component.text(DISCONNECT_REASON)));
    }

    public void register() {
        PacketEvents.getAPI().getEventManager().registerListener(this);
    }

    public void unregister() {
        PacketEvents.getAPI().getEventManager().unregisterListener(this);
    }
}
