package dev.openantiesp.nms.v1_21_11;

import dev.openantiesp.core.geometry.Aabb;
import dev.openantiesp.core.geometry.BlockShape;
import dev.openantiesp.core.geometry.SectionGeometry;
import dev.openantiesp.core.geometry.ShapeTable;
import dev.openantiesp.core.spatial.BlockIndex;
import dev.openantiesp.paper.nativebridge.DisclosureValidationRequest;
import dev.openantiesp.paper.nativebridge.DisclosureValidationResult;
import dev.openantiesp.paper.nativebridge.DisclosureValidationStatus;
import dev.openantiesp.paper.nativebridge.NativeAdapter;
import dev.openantiesp.paper.nativebridge.SectionCaptureResult;
import dev.openantiesp.paper.nativebridge.SectionCaptureStatus;
import java.util.List;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.BasePressurePlateBlock;
import net.minecraft.world.level.block.BaseTorchBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.util.CraftMagicNumbers;

/** Exact Paper 1.21.11 native bridge. */
public final class NativeAdapter_1_21_11 implements NativeAdapter {
    private static final String MINECRAFT_VERSION = "1.21.11";
    private static final int HALO_MIN = -1;
    private static final int HALO_MAX = 16;
    private static final int MAX_SHAPE_BOXES = 256;

    @Override
    public String minecraftVersion() {
        return MINECRAFT_VERSION;
    }

    @Override
    public void selfTest(Material belowZeroReplacement, Material aboveZeroReplacement) {
        if (!MINECRAFT_VERSION.equals(Bukkit.getMinecraftVersion())) {
            throw new IllegalStateException(
                    "Paper adapter " + MINECRAFT_VERSION + " linked on Minecraft " + Bukkit.getMinecraftVersion());
        }
        verifyReplacement(belowZeroReplacement);
        verifyReplacement(aboveZeroReplacement);

        BlockState air = Blocks.AIR.defaultBlockState();
        BlockShape airOcclusion = captureShapeOrNull(air.getOcclusionShape());
        if (!air.isAir()
                || !air.getFluidState().isEmpty()
                || airOcclusion == null
                || !airOcclusion.isEmpty()) {
            throw new IllegalStateException("native air semantics failed self-test");
        }
        BlockState water = Blocks.WATER.defaultBlockState();
        if (water.isAir() || water.getFluidState().isEmpty() || !(water.getBlock() instanceof LiquidBlock)) {
            throw new IllegalStateException("native fluid semantics failed self-test");
        }
        BlockState lava = Blocks.LAVA.defaultBlockState();
        if (lava.isAir() || lava.getFluidState().isEmpty() || !(lava.getBlock() instanceof LiquidBlock)) {
            throw new IllegalStateException("native lava semantics failed self-test");
        }
        verifyStateIdRoundTrip(air);
        verifyStateIdRoundTrip(water);
        verifyStateIdRoundTrip(lava);

        BlockState fullCube = Blocks.STONE.defaultBlockState();
        BlockShape fullCollision = captureShapeOrNull(
                fullCube.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
        if (fullCollision == null || !fullCollision.isFullCube()) {
            throw new IllegalStateException("native full-collision semantics failed self-test");
        }
        BlockState slab = Blocks.STONE_SLAB.defaultBlockState();
        BlockShape slabOutline = captureShapeOrNull(slab.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
        if (!(slab.getBlock() instanceof SlabBlock)
                || slabOutline == null
                || slabOutline.isEmpty()
                || slabOutline.isFullCube()) {
            throw new IllegalStateException("native shaped-block semantics failed self-test");
        }
        verifyStateIdRoundTrip(fullCube);
        verifyStateIdRoundTrip(slab);

        verifyKnownDisclosureShape(Blocks.CHEST.defaultBlockState(), "block entity");
        verifyKnownDisclosureShape(Blocks.WHITE_BED.defaultBlockState(), "bed block entity");
        verifyKnownDisclosureShape(Blocks.REDSTONE_WIRE.defaultBlockState(), "redstone wire");
        verifyKnownDisclosureShape(Blocks.TORCH.defaultBlockState(), "torch");
        verifyKnownDisclosureShape(Blocks.WALL_TORCH.defaultBlockState(), "wall torch");
        verifyKnownDisclosureShape(Blocks.REDSTONE_TORCH.defaultBlockState(), "redstone torch");
        verifyKnownDisclosureShape(Blocks.REDSTONE_WALL_TORCH.defaultBlockState(), "redstone wall torch");
        verifyKnownDisclosureShape(Blocks.STONE_BUTTON.defaultBlockState(), "button");
        verifyKnownDisclosureShape(Blocks.LEVER.defaultBlockState(), "lever");
        verifyKnownDisclosureShape(Blocks.STONE_PRESSURE_PLATE.defaultBlockState(), "pressure plate");
        verifyKnownDisclosureShape(Blocks.REPEATER.defaultBlockState(), "repeater diode");
        verifyKnownDisclosureShape(Blocks.COMPARATOR.defaultBlockState(), "comparator diode");

        BlockState chest = Blocks.CHEST.defaultBlockState();
        BlockState bed = Blocks.WHITE_BED.defaultBlockState();
        if (!chest.hasBlockEntity() || !bed.hasBlockEntity()) {
            throw new IllegalStateException("native block-entity semantics failed self-test");
        }
        verifyCapturedPolicy(Blocks.WATER.defaultBlockState(), BlockShape.FULL_CUBE, BlockShape.FULL_CUBE);
        verifyCapturedPolicy(Blocks.LAVA.defaultBlockState(), BlockShape.FULL_CUBE, BlockShape.FULL_CUBE);
        verifyCapturedPolicy(Blocks.BARRIER.defaultBlockState(), BlockShape.FULL_CUBE, BlockShape.EMPTY);
        verifyFailClosedShapeFallback();
    }

    @Override
    public SectionCaptureResult captureSection(
            World world,
            int chunkX,
            int sectionY,
            int chunkZ,
            long sectionRevision) {
        if (world == null || sectionRevision < 0L) {
            return SectionCaptureResult.unavailable(SectionCaptureStatus.FAILED);
        }
        if (!haloCoordinatesFit(chunkX, chunkZ)) {
            return SectionCaptureResult.unavailable(SectionCaptureStatus.OUT_OF_WORLD);
        }

        try {
            if (!ownsHalo(world, chunkX, chunkZ)) {
                return SectionCaptureResult.unavailable(SectionCaptureStatus.WRONG_THREAD);
            }
            if (!(world instanceof CraftWorld craftWorld)) {
                return SectionCaptureResult.unavailable(SectionCaptureStatus.FAILED);
            }

            ServerLevel level = craftWorld.getHandle();
            if (sectionY < level.getMinSectionY() || sectionY >= level.getMaxSectionY()) {
                return SectionCaptureResult.unavailable(SectionCaptureStatus.OUT_OF_WORLD);
            }

            LevelChunk[][] chunks = loadedHaloChunks(level, chunkX, chunkZ);
            if (chunks == null) {
                return SectionCaptureResult.unavailable(SectionCaptureStatus.UNLOADED);
            }

            SectionGeometry geometry = captureLoaded(level, chunks, chunkX, sectionY, chunkZ);
            return SectionCaptureResult.available(sectionRevision, geometry);
        } catch (RuntimeException exception) {
            return SectionCaptureResult.unavailable(SectionCaptureStatus.FAILED);
        }
    }

    @Override
    public DisclosureValidationResult validateGrant(DisclosureValidationRequest request) {
        Objects.requireNonNull(request, "request");
        World world = request.world();
        if (!blockCoordinatesFit(request.chunkX(), request.chunkZ())) {
            return DisclosureValidationResult.rejected(DisclosureValidationStatus.OUT_OF_WORLD);
        }

        try {
            if (!Bukkit.isOwnedByCurrentRegion(world, request.chunkX(), request.chunkZ())) {
                return DisclosureValidationResult.rejected(DisclosureValidationStatus.WRONG_THREAD);
            }
            if (request.expectedSectionRevision() != request.currentSectionRevision()) {
                return DisclosureValidationResult.rejected(DisclosureValidationStatus.REVISION_MISMATCH);
            }
            if (!(world instanceof CraftWorld craftWorld)) {
                return DisclosureValidationResult.rejected(DisclosureValidationStatus.FAILED);
            }

            ServerLevel level = craftWorld.getHandle();
            if (request.sectionY() < level.getMinSectionY() || request.sectionY() >= level.getMaxSectionY()) {
                return DisclosureValidationResult.rejected(DisclosureValidationStatus.OUT_OF_WORLD);
            }
            LevelChunk chunk = level.getChunkSource().getChunkNow(request.chunkX(), request.chunkZ());
            if (chunk == null) {
                return DisclosureValidationResult.rejected(DisclosureValidationStatus.UNLOADED);
            }

            int blockIndex = request.blockIndex();
            BlockPos position = new BlockPos(
                    blockCoordinate(request.chunkX(), BlockIndex.x(blockIndex)),
                    request.sectionY() * 16 + BlockIndex.y(blockIndex),
                    blockCoordinate(request.chunkZ(), BlockIndex.z(blockIndex)));
            int observedStateId = Block.getId(chunk.getBlockState(position));
            if (observedStateId < 0) {
                return DisclosureValidationResult.rejected(DisclosureValidationStatus.FAILED);
            }
            if (observedStateId != request.expectedNativeStateId()) {
                return DisclosureValidationResult.stateMismatch(observedStateId);
            }
            return DisclosureValidationResult.valid(observedStateId);
        } catch (RuntimeException exception) {
            return DisclosureValidationResult.rejected(DisclosureValidationStatus.FAILED);
        }
    }

    private static SectionGeometry captureLoaded(
            ServerLevel level,
            LevelChunk[][] chunks,
            int chunkX,
            int sectionY,
            int chunkZ) {
        int baseX = chunkX * 16;
        int baseY = sectionY * 16;
        int baseZ = chunkZ * 16;
        int[] sourceStateIds = new int[SectionGeometry.HALO_BLOCK_COUNT];
        BlockShape[] occluderShapes = new BlockShape[BlockIndex.BLOCK_COUNT];
        BlockShape[] disclosureTargetShapes = new BlockShape[BlockIndex.BLOCK_COUNT];

        for (int relativeY = HALO_MIN; relativeY <= HALO_MAX; relativeY++) {
            for (int relativeZ = HALO_MIN; relativeZ <= HALO_MAX; relativeZ++) {
                for (int relativeX = HALO_MIN; relativeX <= HALO_MAX; relativeX++) {
                    int blockX = baseX + relativeX;
                    int blockY = baseY + relativeY;
                    int blockZ = baseZ + relativeZ;
                    BlockPos position = new BlockPos(blockX, blockY, blockZ);
                    BlockState state = stateAt(chunks, chunkX, chunkZ, position);
                    int stateId = Block.getId(state);
                    if (stateId < 0) {
                        throw new IllegalStateException("unregistered native block state");
                    }
                    sourceStateIds[SectionGeometry.haloIndex(relativeX, relativeY, relativeZ)] = stateId;

                    if (isSectionLocal(relativeX, relativeY, relativeZ)) {
                        int blockIndex = BlockIndex.of(relativeX, relativeY, relativeZ);
                        captureBlockShapes(
                                state,
                                level,
                                position,
                                blockIndex,
                                occluderShapes,
                                disclosureTargetShapes);
                    }
                }
            }
        }

        ShapeTable.Builder shapeTableBuilder = ShapeTable.builder();
        int[] occluderShapeIds = new int[BlockIndex.BLOCK_COUNT];
        int[] disclosureTargetShapeIds = new int[BlockIndex.BLOCK_COUNT];
        for (int blockIndex = 0; blockIndex < BlockIndex.BLOCK_COUNT; blockIndex++) {
            occluderShapeIds[blockIndex] = shapeTableBuilder.intern(occluderShapes[blockIndex]);
            disclosureTargetShapeIds[blockIndex] = shapeTableBuilder.intern(disclosureTargetShapes[blockIndex]);
        }

        ShapeTable shapeTable = shapeTableBuilder.build();
        SectionGeometry.Builder geometryBuilder = SectionGeometry.builder(shapeTable);
        for (int relativeY = HALO_MIN; relativeY <= HALO_MAX; relativeY++) {
            for (int relativeZ = HALO_MIN; relativeZ <= HALO_MAX; relativeZ++) {
                for (int relativeX = HALO_MIN; relativeX <= HALO_MAX; relativeX++) {
                    geometryBuilder.setHaloSourceStateId(
                            relativeX,
                            relativeY,
                            relativeZ,
                            sourceStateIds[SectionGeometry.haloIndex(relativeX, relativeY, relativeZ)]);
                }
            }
        }
        for (int blockIndex = 0; blockIndex < BlockIndex.BLOCK_COUNT; blockIndex++) {
            geometryBuilder.set(
                    blockIndex,
                    occluderShapeIds[blockIndex],
                    disclosureTargetShapeIds[blockIndex]);
        }
        return geometryBuilder.build();
    }

    private static void captureBlockShapes(
            BlockState state,
            BlockGetter level,
            BlockPos position,
            int blockIndex,
            BlockShape[] occluderShapes,
            BlockShape[] disclosureTargetShapes) {
        if (state.isAir()) {
            occluderShapes[blockIndex] = BlockShape.EMPTY;
            disclosureTargetShapes[blockIndex] = BlockShape.FULL_CUBE;
            return;
        }
        if (state.getBlock() instanceof LiquidBlock) {
            // V1 models no fog or medium attenuation. Treating a fluid as transparent would prove
            // sight through an arbitrary water/lava column, so fluids conservatively stop DDA.
            occluderShapes[blockIndex] = BlockShape.FULL_CUBE;
            disclosureTargetShapes[blockIndex] = BlockShape.FULL_CUBE;
            return;
        }
        if (state.getRenderShape() == RenderShape.INVISIBLE) {
            setUnknownBlock(blockIndex, occluderShapes, disclosureTargetShapes);
            return;
        }

        if (isKnownDisclosureShape(state)) {
            BlockShape shape;
            try {
                // Connected and stateful shapes must be queried against the captured
                // world and the block's real position, never an origin-only surrogate.
                shape = captureShapeOrNull(state.getShape(level, position));
            } catch (RuntimeException exception) {
                shape = null;
            }
            if (shape != null && !shape.isEmpty()) {
                occluderShapes[blockIndex] = shape;
                disclosureTargetShapes[blockIndex] = shape;
                return;
            }
            setUnknownBlock(blockIndex, occluderShapes, disclosureTargetShapes);
            return;
        }

        BlockShape collisionShape;
        try {
            collisionShape = captureShapeOrNull(state.getCollisionShape(level, position));
        } catch (RuntimeException exception) {
            collisionShape = null;
        }
        if (collisionShape != null && collisionShape.isFullCube()) {
            occluderShapes[blockIndex] = BlockShape.FULL_CUBE;
            BlockShape outlineShape;
            try {
                outlineShape = captureShapeOrNull(state.getShape(level, position));
            } catch (RuntimeException exception) {
                outlineShape = null;
            }
            // A full collision box alone is not disclosure geometry (barrier is the canonical
            // counterexample). Generic full blocks are targets only when their actual outline is
            // also a well-formed full voxel; partial/unknown outlines remain fail-closed.
            disclosureTargetShapes[blockIndex] = outlineShape != null && outlineShape.isFullCube()
                    ? BlockShape.FULL_CUBE
                    : BlockShape.EMPTY;
            return;
        }
        setUnknownBlock(blockIndex, occluderShapes, disclosureTargetShapes);
    }

    private static BlockShape captureShapeOrNull(VoxelShape shape) {
        if (shape == null) {
            return null;
        }
        List<net.minecraft.world.phys.AABB> boxes;
        try {
            boxes = shape.toAabbs();
        } catch (RuntimeException exception) {
            return null;
        }
        if (boxes == null) {
            return null;
        }
        if (boxes.isEmpty()) {
            return BlockShape.EMPTY;
        }
        if (boxes.size() > MAX_SHAPE_BOXES) {
            return null;
        }

        Aabb[] captured = new Aabb[boxes.size()];
        for (int index = 0; index < boxes.size(); index++) {
            net.minecraft.world.phys.AABB box = boxes.get(index);
            if (!validBox(box)) {
                return null;
            }
            captured[index] = new Aabb(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
        }
        return BlockShape.of(captured);
    }

    private static boolean isKnownDisclosureShape(BlockState state) {
        Block block = state.getBlock();
        return state.hasBlockEntity()
                || block instanceof RedStoneWireBlock
                || block instanceof BaseTorchBlock
                || block instanceof ButtonBlock
                || block instanceof LeverBlock
                || block instanceof BasePressurePlateBlock
                || block instanceof DiodeBlock
                || block instanceof SlabBlock
                || block instanceof StairBlock
                || block instanceof DoorBlock
                || block instanceof TrapDoorBlock
                || block instanceof FenceBlock
                || block instanceof WallBlock
                || block instanceof IronBarsBlock;
    }

    private static void setUnknownBlock(
            int blockIndex,
            BlockShape[] occluderShapes,
            BlockShape[] disclosureTargetShapes) {
        occluderShapes[blockIndex] = BlockShape.FULL_CUBE;
        disclosureTargetShapes[blockIndex] = BlockShape.EMPTY;
    }

    private static void verifyKnownDisclosureShape(BlockState state, String family) {
        verifyStateIdRoundTrip(state);
        if (!isKnownDisclosureShape(state)) {
            throw new IllegalStateException("native " + family + " allowlist semantics failed self-test");
        }
        BlockShape shape = captureShapeOrNull(state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
        if (shape == null || shape.isEmpty()) {
            throw new IllegalStateException("native " + family + " outline semantics failed self-test");
        }
    }

    private static void verifyFailClosedShapeFallback() {
        BlockShape[] occluderShapes = new BlockShape[1];
        BlockShape[] disclosureTargetShapes = new BlockShape[1];
        setUnknownBlock(0, occluderShapes, disclosureTargetShapes);
        if (occluderShapes[0] != BlockShape.FULL_CUBE
                || disclosureTargetShapes[0] != BlockShape.EMPTY) {
            throw new IllegalStateException("native unknown-shape fallback failed self-test");
        }
    }

    private static void verifyCapturedPolicy(
            BlockState state,
            BlockShape expectedOccluder,
            BlockShape expectedTarget) {
        BlockShape[] occluders = new BlockShape[1];
        BlockShape[] targets = new BlockShape[1];
        captureBlockShapes(
                state, EmptyBlockGetter.INSTANCE, BlockPos.ZERO, 0, occluders, targets);
        if (occluders[0] != expectedOccluder || targets[0] != expectedTarget) {
            throw new IllegalStateException("native disclosure policy failed self-test for " + state);
        }
    }

    private static boolean validBox(net.minecraft.world.phys.AABB box) {
        return box != null
                && Double.isFinite(box.minX)
                && Double.isFinite(box.minY)
                && Double.isFinite(box.minZ)
                && Double.isFinite(box.maxX)
                && Double.isFinite(box.maxY)
                && Double.isFinite(box.maxZ)
                && box.minX >= 0.0
                && box.minY >= 0.0
                && box.minZ >= 0.0
                && box.maxX <= 1.0
                && box.maxY <= 1.0
                && box.maxZ <= 1.0
                && box.minX < box.maxX
                && box.minY < box.maxY
                && box.minZ < box.maxZ;
    }

    private static LevelChunk[][] loadedHaloChunks(ServerLevel level, int chunkX, int chunkZ) {
        LevelChunk[][] chunks = new LevelChunk[3][3];
        for (int offsetX = -1; offsetX <= 1; offsetX++) {
            for (int offsetZ = -1; offsetZ <= 1; offsetZ++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX + offsetX, chunkZ + offsetZ);
                if (chunk == null) {
                    return null;
                }
                chunks[offsetX + 1][offsetZ + 1] = chunk;
            }
        }
        return chunks;
    }

    private static BlockState stateAt(
            LevelChunk[][] chunks,
            int centerChunkX,
            int centerChunkZ,
            BlockPos position) {
        int offsetX = Math.floorDiv(position.getX(), 16) - centerChunkX;
        int offsetZ = Math.floorDiv(position.getZ(), 16) - centerChunkZ;
        return chunks[offsetX + 1][offsetZ + 1].getBlockState(position);
    }

    private static boolean ownsHalo(World world, int chunkX, int chunkZ) {
        for (int offsetX = -1; offsetX <= 1; offsetX++) {
            for (int offsetZ = -1; offsetZ <= 1; offsetZ++) {
                if (!Bukkit.isOwnedByCurrentRegion(world, chunkX + offsetX, chunkZ + offsetZ)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isSectionLocal(int relativeX, int relativeY, int relativeZ) {
        return relativeX >= 0 && relativeX < 16
                && relativeY >= 0 && relativeY < 16
                && relativeZ >= 0 && relativeZ < 16;
    }

    private static boolean haloCoordinatesFit(int chunkX, int chunkZ) {
        long minX = ((long) chunkX << 4) - 1L;
        long maxX = ((long) chunkX << 4) + 16L;
        long minZ = ((long) chunkZ << 4) - 1L;
        long maxZ = ((long) chunkZ << 4) + 16L;
        return minX >= Integer.MIN_VALUE && maxX <= Integer.MAX_VALUE
                && minZ >= Integer.MIN_VALUE && maxZ <= Integer.MAX_VALUE
                && chunkX > Integer.MIN_VALUE && chunkX < Integer.MAX_VALUE
                && chunkZ > Integer.MIN_VALUE && chunkZ < Integer.MAX_VALUE;
    }

    private static boolean blockCoordinatesFit(int chunkX, int chunkZ) {
        long minX = (long) chunkX << 4;
        long maxX = minX + 15L;
        long minZ = (long) chunkZ << 4;
        long maxZ = minZ + 15L;
        return minX >= Integer.MIN_VALUE && maxX <= Integer.MAX_VALUE
                && minZ >= Integer.MIN_VALUE && maxZ <= Integer.MAX_VALUE;
    }

    private static int blockCoordinate(int chunkCoordinate, int localCoordinate) {
        return chunkCoordinate * 16 + localCoordinate;
    }

    private static void verifyReplacement(Material material) {
        Objects.requireNonNull(material, "replacement material");
        BlockState state = CraftMagicNumbers.getBlock(material).defaultBlockState();
        verifyStateIdRoundTrip(state);
        BlockShape occlusionShape = captureShapeOrNull(state.getOcclusionShape());
        if (state.isAir()
                || !state.getFluidState().isEmpty()
                || occlusionShape == null
                || !occlusionShape.isFullCube()) {
            throw new IllegalStateException("replacement is not a native full-cube occluder: " + material);
        }
    }

    private static void verifyStateIdRoundTrip(BlockState state) {
        int stateId = Block.getId(state);
        if (stateId < 0 || Block.stateById(stateId) != state) {
            throw new IllegalStateException("native block-state registry round trip failed");
        }
    }
}
