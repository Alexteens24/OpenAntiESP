package dev.openantiesp.paper.authoritative;

import java.util.Objects;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockCookEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockReceiveGameEvent;
import org.bukkit.event.block.BlockRedstoneEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.CampfireStartEvent;
import org.bukkit.event.block.CauldronLevelChangeEvent;
import org.bukkit.event.block.EntityBlockFormEvent;
import org.bukkit.event.block.FluidLevelChangeEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.block.MoistureChangeEvent;
import org.bukkit.event.block.SculkBloomEvent;
import org.bukkit.event.block.SpongeAbsorbEvent;
import org.bukkit.event.block.TNTPrimeEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityEnterBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerHarvestBlockEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkPopulateEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.PortalCreateEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.event.world.WorldUnloadEvent;

/**
 * Broad mutation signal adapter. Events never attempt to reconstruct a state; they invalidate the
 * owning authoritative snapshot and every one-block-halo dependant before queuing a resnapshot.
 * Mutation handlers deliberately run at LOWEST and do not ignore cancellation: invalidating before
 * later handlers/world application is required for disclosure safety, while a subsequently
 * cancelled event merely causes a conservative recapture of unchanged geometry.
 */
final class WorldMutationObserver implements Listener {
    private final AuthoritativeSnapshotService service;

    WorldMutationObserver(AuthoritativeSnapshotService service) {
        this.service = Objects.requireNonNull(service, "service");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlockBreak(BlockBreakEvent event) {
        mark(event.getBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlockPlace(BlockPlaceEvent event) {
        mark(event.getBlockPlaced());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMultiPlace(BlockMultiPlaceEvent event) {
        batch(() -> {
            for (BlockState state : event.getReplacedBlockStates()) {
                mark(state);
            }
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBurn(BlockBurnEvent event) {
        mark(event.getBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFade(BlockFadeEvent event) {
        mark(event.getBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onForm(BlockFormEvent event) {
        mark(event.getBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntityForm(EntityBlockFormEvent event) {
        mark(event.getBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onGrow(BlockGrowEvent event) {
        mark(event.getBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSpread(BlockSpreadEvent event) {
        batch(() -> {
            mark(event.getBlock());
            mark(event.getSource());
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onLeavesDecay(LeavesDecayEvent event) {
        mark(event.getBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFluidLevel(FluidLevelChangeEvent event) {
        mark(event.getBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFluidMove(BlockFromToEvent event) {
        batch(() -> {
            mark(event.getBlock());
            mark(event.getToBlock());
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMoisture(MoistureChangeEvent event) {
        mark(event.getBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPhysics(BlockPhysicsEvent event) {
        batch(() -> {
            mark(event.getBlock());
            mark(event.getSourceBlock());
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onRedstone(BlockRedstoneEvent event) {
        mark(event.getBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onIgnite(BlockIgniteEvent event) {
        mark(event.getBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDispense(BlockDispenseEvent event) {
        mark(event.getBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCook(BlockCookEvent event) {
        mark(event.getBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCampfireStart(CampfireStartEvent event) {
        mark(event.getBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCauldron(CauldronLevelChangeEvent event) {
        mark(event.getBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSculk(SculkBloomEvent event) {
        mark(event.getBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onGameEvent(BlockReceiveGameEvent event) {
        mark(event.getBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPrime(TNTPrimeEvent event) {
        mark(event.getBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        mark(event.getBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntityEnterBlock(EntityEnterBlockEvent event) {
        mark(event.getBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlockExplosion(BlockExplodeEvent event) {
        batch(() -> {
            mark(event.getBlock());
            for (Block block : event.blockList()) {
                mark(block);
            }
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntityExplosion(EntityExplodeEvent event) {
        batch(() -> {
            for (Block block : event.blockList()) {
                mark(block);
            }
        });
    }

    // Mutable affected-block lists may be extended by NORMAL/HIGH listeners.
    // Re-read the final list at MONITOR while the Bukkit event is still inside
    // the pre-application dispatch. Duplicate dirty marks coalesce.
    @EventHandler(priority = EventPriority.MONITOR)
    public void onBlockExplosionFinal(BlockExplodeEvent event) {
        onBlockExplosion(event);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityExplosionFinal(EntityExplodeEvent event) {
        onEntityExplosion(event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        batch(() -> {
            mark(event.getBlock());
            for (Block block : event.getBlocks()) {
                mark(block);
                markOffset(block, event.getDirection().getModX(), event.getDirection().getModY(),
                        event.getDirection().getModZ());
            }
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        batch(() -> {
            mark(event.getBlock());
            for (Block block : event.getBlocks()) {
                mark(block);
                markOffset(block, event.getDirection().getModX(), event.getDirection().getModY(),
                        event.getDirection().getModZ());
                markOffset(block, -event.getDirection().getModX(), -event.getDirection().getModY(),
                        -event.getDirection().getModZ());
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPistonExtendFinal(BlockPistonExtendEvent event) {
        onPistonExtend(event);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPistonRetractFinal(BlockPistonRetractEvent event) {
        onPistonRetract(event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSponge(SpongeAbsorbEvent event) {
        batch(() -> {
            mark(event.getBlock());
            for (BlockState state : event.getBlocks()) {
                mark(state);
            }
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFertilize(BlockFertilizeEvent event) {
        batch(() -> {
            mark(event.getBlock());
            for (BlockState state : event.getBlocks()) {
                mark(state);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSpongeFinal(SpongeAbsorbEvent event) {
        onSponge(event);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onFertilizeFinal(BlockFertilizeEvent event) {
        onFertilize(event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onStructureGrow(StructureGrowEvent event) {
        if (!service.isWorld(event.getWorld())) {
            return;
        }
        batch(() -> {
            for (BlockState state : event.getBlocks()) {
                mark(state);
            }
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPortalCreate(PortalCreateEvent event) {
        if (!service.isWorld(event.getWorld())) {
            return;
        }
        batch(() -> {
            for (BlockState state : event.getBlocks()) {
                mark(state);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onStructureGrowFinal(StructureGrowEvent event) {
        onStructureGrow(event);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPortalCreateFinal(PortalCreateEvent event) {
        onPortalCreate(event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        batch(() -> {
            mark(event.getBlockClicked());
            markOffset(event.getBlockClicked(), event.getBlockFace().getModX(), event.getBlockFace().getModY(),
                    event.getBlockFace().getModZ());
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBucketFill(PlayerBucketFillEvent event) {
        batch(() -> {
            mark(event.getBlockClicked());
            markOffset(event.getBlockClicked(), event.getBlockFace().getModX(), event.getBlockFace().getModY(),
                    event.getBlockFace().getModZ());
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHarvest(PlayerHarvestBlockEvent event) {
        mark(event.getHarvestedBlock());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChunkLoad(ChunkLoadEvent event) {
        if (service.isWorld(event.getWorld())) {
            service.handleChunkLoad(event.getChunk().getX(), event.getChunk().getZ());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChunkPopulate(ChunkPopulateEvent event) {
        if (service.isWorld(event.getWorld())) {
            service.handleChunkPopulation(event.getChunk().getX(), event.getChunk().getZ());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChunkUnload(ChunkUnloadEvent event) {
        if (service.isWorld(event.getWorld())) {
            service.handleChunkUnload(event.getChunk().getX(), event.getChunk().getZ());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onWorldUnload(WorldUnloadEvent event) {
        if (service.isWorld(event.getWorld())) {
            service.handleWorldUnload();
        }
    }

    private void mark(Block block) {
        if (block != null && service.isWorld(block.getWorld())) {
            service.markDirtyBlock(block.getX(), block.getY(), block.getZ());
        }
    }

    private void batch(Runnable invalidations) {
        service.runInvalidationBatch(invalidations);
    }

    private void mark(BlockState state) {
        if (state != null && service.isWorld(state.getWorld())) {
            service.markDirtyBlock(state.getX(), state.getY(), state.getZ());
        }
    }

    private void markOffset(Block block, int xOffset, int yOffset, int zOffset) {
        World world = block.getWorld();
        if (service.isWorld(world)) {
            service.markDirtyBlock(
                    block.getX() + xOffset, block.getY() + yOffset, block.getZ() + zOffset);
        }
    }
}
