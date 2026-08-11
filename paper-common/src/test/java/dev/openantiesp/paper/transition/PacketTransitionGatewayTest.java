package dev.openantiesp.paper.transition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.openantiesp.core.geometry.GeometryReadSet;
import dev.openantiesp.core.geometry.SectionGeometry;
import dev.openantiesp.core.geometry.SectionLookup;
import dev.openantiesp.core.geometry.SectionSlot;
import dev.openantiesp.core.geometry.ShapeTable;
import dev.openantiesp.core.presentation.UpstreamBlockEntityState;
import dev.openantiesp.core.presentation.UpstreamLightState;
import dev.openantiesp.core.presentation.UpstreamSectionBaseline;
import dev.openantiesp.core.presentation.UpstreamSectionPresentation;
import dev.openantiesp.core.spatial.CellIndex;
import dev.openantiesp.core.spatial.CoordinatePacker;
import dev.openantiesp.core.viewer.ViewerChunkState;
import dev.openantiesp.core.viewer.ViewerEpochSnapshot;
import dev.openantiesp.core.viewer.ViewerState;
import dev.openantiesp.core.visibility.CellDisclosureGrant;
import dev.openantiesp.paper.config.ProtectionSettings;
import dev.openantiesp.paper.nativebridge.DisclosureValidationRequest;
import dev.openantiesp.paper.nativebridge.DisclosureValidationResult;
import dev.openantiesp.paper.nativebridge.NativeAdapter;
import dev.openantiesp.paper.nativebridge.SectionCaptureResult;
import dev.openantiesp.paper.nativebridge.SectionCaptureStatus;
import dev.openantiesp.paper.presentation.PaperBlockEntityPresentation;
import dev.openantiesp.paper.viewer.ViewerSession;
import dev.openantiesp.paper.visibility.VisibilityTransition;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

final class PacketTransitionGatewayTest {
    private static final String WORLD_KEY = "minecraft:overworld";

    @Test
    void axPresentationIdMayDifferFromNativeIdAndGatewayStillSends() {
        UUID viewerId = UUID.randomUUID();
        World world = world();
        Player player = player(viewerId, world);
        ViewerState state = new ViewerState(viewerId, WORLD_KEY, 1L << 20);
        ViewerSession session = new ViewerSession(
                state,
                new ProtectionSettings("world", 0, 16, "stone", "deepslate", 0, 1, false),
                -64,
                320);

        long chunkKey = CoordinatePacker.chunkKey(0, 0);
        long clientChunkGeneration = 3L;
        ViewerChunkState chunk = state.loadChunk(chunkKey, clientChunkGeneration, 0, 1);
        int cellIndex = 0;
        int blockBit = 0;
        int blockIndex = CellIndex.blockIndex(cellIndex, blockBit);
        long desiredMask = 1L << blockBit;

        int presentationStateId = 41;
        int nativeStateId = 9_001;
        int[] upstream = new int[UpstreamSectionBaseline.BLOCK_COUNT];
        Arrays.fill(upstream, 7);
        upstream[blockIndex] = presentationStateId;
        UpstreamSectionBaseline baseline = UpstreamSectionBaseline.capture(0, upstream, ignored -> 7);
        assertTrue(state.presentationStore().put(
                chunkKey,
                new UpstreamSectionPresentation(
                        baseline,
                        UpstreamBlockEntityState.knownEmpty(),
                        UpstreamLightState.canonicalZero())));

        SectionGeometry geometry = completeGeometry(nativeStateId);
        long targetSectionKey = CoordinatePacker.sectionKey(0, 0, 0);
        SectionSlot target = SectionSlot.clean(12L, 8L, geometry);
        SectionLookup lookup = sectionKey -> sectionKey == targetSectionKey ? target : SectionSlot.ABSENT;
        GeometryReadSet readSet = readSet(targetSectionKey, target);

        ViewerEpochSnapshot epochs = state.epochs();
        CellDisclosureGrant grant = new CellDisclosureGrant(
                targetSectionKey,
                cellIndex,
                desiredMask,
                epochs.viewerEpoch(),
                epochs.eyeEpoch(),
                epochs.protectionConfigEpoch(),
                clientChunkGeneration,
                readSet);
        chunk.section(0).desired().install(grant);

        AtomicReference<DisclosureValidationRequest> validation = new AtomicReference<>();
        NativeAdapter adapter = acceptingAdapter(validation);
        RecordingPacketSink packets = new RecordingPacketSink();
        AtomicLong acknowledged = new AtomicLong(-1L);
        PacketTransitionGateway gateway = new PacketTransitionGateway(
                requested -> requested.equals(viewerId) ? Optional.of(session) : Optional.empty(),
                adapter,
                (ignored, operation) -> operation.execute(lookup),
                packets,
                requested -> requested.equals(viewerId) ? player : null,
                (ignoredWorld, ignoredChunkX, ignoredChunkZ) -> true,
                (ignoredPlayer, reason, failure) -> {
                    throw new AssertionError(reason, failure);
                });
        gateway.bindAcknowledger((transition, deliveredMask) -> {
            acknowledged.set(deliveredMask);
            return true;
        });

        gateway.requestTransition(new VisibilityTransition(
                viewerId,
                WORLD_KEY,
                chunkKey,
                clientChunkGeneration,
                0,
                cellIndex,
                desiredMask,
                0L,
                epochs,
                grant));

        assertEquals(1, packets.blockPackets.size());
        assertEquals(
                List.of(new BlockStateDelta(blockIndex, presentationStateId)),
                packets.blockPackets.getFirst().blocks());
        DisclosureValidationRequest request = validation.get();
        assertNotNull(request);
        assertEquals(nativeStateId, request.expectedNativeStateId());
        assertEquals(desiredMask, acknowledged.get());
    }

    private static GeometryReadSet readSet(long sectionKey, SectionSlot slot) {
        GeometryReadSet.Builder builder = GeometryReadSet.builder();
        assertTrue(builder.add(sectionKey, slot));
        return builder.build();
    }

    private static SectionGeometry completeGeometry(int nativeStateId) {
        SectionGeometry.Builder builder = SectionGeometry.builder(ShapeTable.basic()).fillAir();
        for (int y = -1; y <= 16; y++) {
            for (int z = -1; z <= 16; z++) {
                for (int x = -1; x <= 16; x++) {
                    builder.setHaloSourceStateId(x, y, z, nativeStateId);
                }
            }
        }
        return builder.build();
    }

    private static NativeAdapter acceptingAdapter(
            AtomicReference<DisclosureValidationRequest> validation) {
        return new NativeAdapter() {
            @Override
            public String minecraftVersion() {
                return "test";
            }

            @Override
            public void selfTest(Material belowZeroReplacement, Material aboveZeroReplacement) {
            }

            @Override
            public SectionCaptureResult captureSection(
                    World world,
                    int chunkX,
                    int sectionY,
                    int chunkZ,
                    long sectionRevision) {
                return SectionCaptureResult.unavailable(SectionCaptureStatus.FAILED);
            }

            @Override
            public DisclosureValidationResult validateGrant(DisclosureValidationRequest request) {
                validation.set(request);
                return DisclosureValidationResult.valid(request.expectedNativeStateId());
            }
        };
    }

    private static World world() {
        NamespacedKey key = Objects.requireNonNull(NamespacedKey.fromString(WORLD_KEY));
        return proxy(World.class, (method, arguments) -> switch (method) {
            case "getKey" -> key;
            case "getName" -> "world";
            default -> defaultValue(World.class, method);
        });
    }

    private static Player player(UUID viewerId, World world) {
        return proxy(Player.class, (method, arguments) -> switch (method) {
            case "getUniqueId" -> viewerId;
            case "getWorld" -> world;
            case "isOnline" -> true;
            default -> defaultValue(Player.class, method);
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, Invocation invocation) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(),
                new Class<?>[] {type},
                (instance, method, arguments) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "toString" -> type.getSimpleName() + "[test]";
                            case "hashCode" -> System.identityHashCode(instance);
                            case "equals" -> instance == arguments[0];
                            default -> throw new AssertionError(method);
                        };
                    }
                    return invocation.invoke(method.getName(), arguments);
                });
    }

    private static Object defaultValue(Class<?> owner, String method) {
        throw new AssertionError("unexpected " + owner.getSimpleName() + " method: " + method);
    }

    @FunctionalInterface
    private interface Invocation {
        Object invoke(String method, Object[] arguments);
    }

    private static final class RecordingPacketSink implements TransitionPacketSink {
        private final List<SectionBlockDelta> blockPackets = new ArrayList<>();

        @Override
        public void requireCompatible(Player player) {
        }

        @Override
        public void executeOnChannel(Player player, Runnable operation) {
            operation.run();
        }

        @Override
        public void sendBlockChangesSilently(Player player, SectionBlockDelta delta) {
            blockPackets.add(delta);
        }

        @Override
        public void sendBlockEntitySilently(Player player, PaperBlockEntityPresentation blockEntity) {
            throw new AssertionError("no block entity was captured for this test");
        }
    }
}
