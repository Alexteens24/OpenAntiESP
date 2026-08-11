# OpenAntiESP

OpenAntiESP is a proof-based underground world-data obfuscator for Paper. It does not detect cheats. A protected block is disclosed to a viewer only after the server proves a clear line from the player's eye to that block's target shape. `UNKNOWN` is masked; absence of proof is never permission to disclose.

This repository is an implementation-stage V1, not yet a production-certified release. The unit and artifact audits described below run in CI/builds, but the sealed-base, mining, teleport, piston, explosion, chunk-border, and Paper Anti-Xray scenarios still require automated tests against both exact Paper server builds before deployment should be considered safe.

## Exact runtime matrix

OpenAntiESP intentionally ships one artifact per exact Paper line. Do not combine the adapters into one JAR and do not use either artifact on a different build.

| Artifact | Exact Minecraft/Paper | Paper build | Runtime JDK | Compiled adapter |
|---|---:|---:|---:|---:|
| `OpenAntiESP-paper-1.21.11-build132-<version>.jar` | 1.21.11 | 132 | 21+ | Java 21 |
| `OpenAntiESP-paper-26.2-build84-<version>.jar` | 26.2 | 84 | 25+ | Java 25 |

Both variants require PacketEvents **2.13.0** as a hard, server-provided dependency. Only clients using the server's native protocol are accepted; translated protocol endpoints are rejected rather than passed through insecurely. V1 supports only the vanilla `minecraft:overworld`, with no custom chunk generator, and only section-aligned protection ranges.

The 1.21.11 artifact emits Java 21-compatible class files for the shared code and native adapter and runs on JDK 21 or newer. Gradle itself is pinned to JDK 25. The 26.2 artifact and its Paper runtime require JDK 25 or newer.

## Security model

The implementation keeps four different kinds of state separate:

1. `AuthoritativeGeometry` is captured on the owning Paper thread and published as immutable primitive section snapshots for worker raycasts. Packet traffic is only a dirty signal; it is not authoritative geometry.
2. `UpstreamPresentation` is the per-viewer block, block-entity, and light presentation produced by Paper and earlier packet transformations.
3. `DesiredVisibility` records proof results. Only `PROVEN_VISIBLE` can produce a disclosure grant.
4. `DeliveredClientState` records what this plugin actually sent, so reveal and re-hide transitions are explicit and stale work can be rejected.

The visibility core uses 16³ sections, 4³ acceleration cells, compact full/empty/complex shapes, hierarchical 3D DDA, exact block masks, bounded work queues, viewer/client epochs, chunk generations, and geometry read-set validation. Unknown or unavailable geometry, missing upstream presentation, exhausted work budgets, stale epochs, unsupported shapes, and transition failures all remain masked.

Unknown block collision shapes are treated as full occluders and empty disclosure targets. That may hide too much, but cannot create visibility permission. Supported compact shapes include the common slab, stair, door, trapdoor, fence, wall, and pane families.

## Packet and presentation boundary

PacketEvents is the packet abstraction and NMS is restricted to two tiny, exact-version adapters. NMS is used where Paper and PacketEvents cannot provide an immutable, no-load section snapshot or an exact live state/revision validation. Core visibility code never accesses Bukkit or NMS.

The outgoing boundary currently composes or suppresses protected data in chunk data, single and multi-block changes, block entities, light updates, block actions, break animations, explosions, relevant level events, sign/NBT paths, unloads, and debug packets. Chunk packets are masked before their first delivery. Dynamic reveal data comes from the captured upstream presentation, never from a fresh world read, so revealing cannot bypass Paper Anti-Xray.

The recommended server pairing is:

```text
Paper Anti-Xray engine-mode: 1  -> ore presentation
OpenAntiESP                    -> cavity/base disclosure
```

## Light policy

V1 uses a deliberately conservative canonical-zero policy. Both block light and sky light are zeroed for the protected section range plus the configured propagation halo, and remain canonical zero during reveal/re-hide transitions. Upstream light arrays are cloned before masking. This closes the light-pattern side channel at the cost of inaccurate underground lighting on the client.

## Build

JDK 25 is required to run Gradle:

```bash
./gradlew clean test
./gradlew :distribution-1_21_11:shadowJar
./gradlew :distribution-26_2:shadowJar
```

Artifacts are written to:

```text
distribution-1_21_11/build/libs/
distribution-26_2/build/libs/
```

Every distribution test opens its own shaded JAR and verifies that:

- the exact native adapter is present and the other version's adapter is absent;
- the adapter bytecode target matches its version line;
- `plugin.yml` has the exact API version;
- the Mojang production mappings manifest marker is present;
- Paper, Bukkit, NMS, and PacketEvents provided classes were not shaded.

The remaining tests cover coordinate packing at negative coordinates, section/cell geometry, proof-only DDA behavior, conservative composition, presentation primitives, work budgets, authoritative repository/dirty queues, light masking, heightmap sanitization, and architectural dependency boundaries.

## Default configuration

```yaml
worlds:
  world:
    enabled: true

protection:
  min-y: -64
  max-y: 16

replacement:
  below-zero: DEEPSLATE
  above-zero: STONE

visibility:
  near-player-radius: 4

resource-limits:
  per-viewer-cache-mib: 32

debug:
  metrics: false
```

`min-y` and exclusive `max-y` must both be divisible by 16. Invalid or unsupported runtime/configuration state fails startup closed.

## V1 boundaries

V1 does not provide player or mob ESP protection, sound or general particle filtering, cheat detection, behavior analysis, ore replacement, Portal Graph/PVS, persistent base storage, or Folia support. It uses a global geometry epoch for conservative invalidation and does not yet optimize ray dependencies into regional epochs. It also does not support partial boundary sections, custom dimensions/generators, ViaVersion-style translated clients, or Paper builds outside the exact matrix above.

Before production use, run the live integration matrix on both artifacts with Paper Anti-Xray mode 1 enabled. A green unit build alone is not evidence that every wire-level ordering and side channel remains safe on a real client.
