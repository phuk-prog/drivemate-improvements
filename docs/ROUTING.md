# How DriveMate plans routes (Dec 2026)

Line references are to `app/src/main/java/com/drivemate/app/` on branch `agent/routing-engine`.

## One entry point already exists

Every route request goes through the same path:

1. `SessionRouting.calculate` (SessionRouting.java:32). It tries DriveMate's own router first. TomTom (`OnlineFirst.route`) is used only if the local router returns nothing **and** the user has consented and set a key.
2. `NativeRegionalRouter.plan` (NativeRegionalRouter.java:53). This picks the engine:
   - **The routing core**, if installed: `CoreRouter.installed` (:54), then `core.route` (:57), which uses `DmCoreEngine.routes` (DmCoreEngine.java:761). This is the national file (`uk.dmcore`, memory-mapped contraction hierarchy) plus its sidecar `uk.dmcore.ways` (`CoreWays`).
   - **If the core is missing, or finds no route:** the regional road packs. `NativeRegionPacks.candidates` (:60), then `region.engine.route` (:65), which is the `DmTileEngine` A* over `.dmt.gz` tiles.
3. Alternatives follow the same path: `SessionRouting.alternative` / `secondAlternative` (SessionRouting.java:41,47), then `NativeRegionalRouter.alternative` / `secondAlternative`.

So engine selection is already in one class. The duplication is in the **data**, not the choice.

## Which features come from where

| Feature | Core route (`CoreRouter.convert`, CoreRouter.java:65) | Tile route (`NativeRegionalRouter.convert`) |
|---|---|---|
| Turn-by-turn steps | `NativeManeuvers.steps`, tags from `CoreWays` | same, tags from `DmTileEngine.routeTags` |
| Legal turn choices and junction exits | from the core's exits | `legalChoices`, `junctionDetails` (DmTileEngine.java:735) |
| Motorway lane count at a merge or lane gain | **No** (CoreRouter.java:83) | Yes (`motorwayEnds`, DmTileEngine.java:765) |
| Lanes and speed limits | Yes (way tags in `CoreWays`) | Yes |
| Road names | Yes (`route.wayNames`) | Yes |
| Cameras, crossings, calming on the route | Yes (`CoreWays` node tags) | Yes (`routeIntelligence`, DmTileEngine.java:655) |
| Average-speed zones (enforcement relations) | **No**: an empty array is passed (CoreRouter.java:131) | Yes |
| Drawn road picture for the route (`nativeScene`) | **No** | Yes (`DmUnifiedRegion.nativeScene`, DmUnifiedRegion.java:90) |

Some features use the **tiles only, even when the core is installed**:

- **Free-drive road context and speed cameras:** `NativeRegionalRouter.roadContext` (:118), which calls `boundedFeatures` and `speedCameras` (DmTileEngine.java:666). Called from MainActivity.java:3247 and NativeMapController.java:201.
- **Place search:** `NativeRegionalRouter.search` (:138), which calls `DmTileEngine.regionalSearch`. Also `PackSearch` over tiles (MainActivity.java:2237).
- **Route preview map picture:** `DmUnifiedRegion` display contexts (DmUnifiedRegion.java:65-81).

`DmTileEngine` is still also the turn-restriction source for its own A* search (`TurnRestrictions.allowed`).

## What one engine plus one road-detail store would need

1. **Route on the core only.** Keep the tile A* only as a fallback until the core covers every region the app sells. The core is UK-wide, so in practice the tile A* only runs when the core isn't downloaded.
2. **Put the tile-only facts into the core's sidecar,** so they're available offline without tiles:
   - enforcement relations (average-speed zones);
   - motorway carriageway end lane counts, which could be precomputed per junction node;
   - an index of named places and addresses for search.

   These are map-repo build changes (`lab/core/export.py`), and that repo waits for the owner's start.
3. **Free-drive context:** read the ways near the car from the core and its sidecar (the core has a grid of segments per cell, `cellKeys`/`cellSegments`) instead of parsing tiles.
4. **Display:** the drawn road picture is a separate job, the map display from PMTiles, and does not need routing tiles at all.

Until steps 2 and 3 exist, removing `DmTileEngine` would lose average-speed zones, merge lane counts, free-drive cameras and place search.

## Dead or developer-only paths

- `NativeRegionalRouter.reroutePreview` and the two-argument `preview(from,to)`: no callers. **Removed** on this branch.
- `DmPilotScreen` and `DmNavigationSession` (a separate tile-only navigation loop): reachable only from the Developer settings entry 29 (SettingsController.java:209). Kept. Candidates for removal once the developer tools are no longer needed.
- `NativeMapPreviewActivity`: developer map preview (SettingsController.java:195). It is registered in the manifest. Kept.
