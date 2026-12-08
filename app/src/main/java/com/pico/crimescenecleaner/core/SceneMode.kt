package com.pico.crimescenecleaner.core

/**
 * Runtime container mode controlling whether Episode 1 renders a full-immersive virtual room
 * or future Passthrough MR anchors onto detected physical room surfaces.
 */
enum class SceneMode {
    VR_STAGE,
    MR_PASSTHROUGH,
}

data class Vec2f(val x: Float, val z: Float)

data class Vec3f(val x: Float, val y: Float, val z: Float)

/** Axis-aligned 2D collider box in XZ ground plane (meters). */
data class Aabb2D(
    val minX: Float,
    val maxX: Float,
    val minZ: Float,
    val maxZ: Float,
    val label: String = "",
)

/** Axis-aligned surface patch where cleanable bloodstain tiles may live. */
data class CleanableSurfaceSpec(
    val id: String,
    val isFloor: Boolean,
    val minX: Float,
    val maxX: Float,
    val yBottom: Float,
    val yTop: Float,
    val minZ: Float,
    val maxZ: Float,
    val cols: Int,
    val rows: Int,
)

/** Supplies room bounds, navigation obstacles, stain regions, and anchor zones per SceneMode & Episode. */
interface SurfaceAnchorProvider {
    val mode: SceneMode
    val playerSpawn: Vec3f
    val bucketSpawn: Vec3f
    val extractionZoneCenter: Vec3f
    val extractionZoneRadius: Float
    val bioPodPos: Vec3f
        get() = extractionZoneCenter
    val wasteCratePos: Vec3f
        get() = Vec3f(extractionZoneCenter.x + 0.35f, 0.012f, extractionZoneCenter.z + 0.35f)
    val faucetZoneCenter: Vec3f
    val faucetZoneRadius: Float
    val drainZoneCenter: Vec3f
        get() = faucetZoneCenter
    val drainZoneRadius: Float
        get() = faucetZoneRadius
    val wallAndFurnitureColliders: List<Aabb2D>
    val fullHeightWallBlockers: List<Aabb2D>
    val cleanableSurfaces: List<CleanableSurfaceSpec>
    val walkableFloorZones: List<Aabb2D>
        get() = listOf(
            Aabb2D(-3.12f, 4.68f, -3.12f, 1.46f, "Main"),
            Aabb2D(-1.32f, 1.32f, 1.30f, 3.48f, "Foyer"),
        )
    val furnitureClampBounds: Aabb2D
        get() = Aabb2D(-2.65f, 4.35f, -2.85f, 3.25f, "FurnBounds")
    val northWallZ: Float
        get() = -3.17f
}

/** Episode 1 ("404 Neon Loft") full-immersive cyberpunk apartment geometry specs (in meters). */
class VrApartmentAnchorProvider : SurfaceAnchorProvider {
    override val mode: SceneMode = SceneMode.VR_STAGE

    // Player starts in foyer doorway facing -Z directly toward Living blood pool, bucket & work floodlight
    override val playerSpawn = Vec3f(0.0f, 0.0f, 1.95f)
    override val bucketSpawn = Vec3f(-0.98f, 0.0f, 1.18f)
    // Tactile Extraction Bay along Foyer East/South mat: Cryo Bio-Pod for body + Waste Compactor bin for trash!
    override val extractionZoneCenter = Vec3f(0.96f, 0.011f, 2.52f)
    override val extractionZoneRadius = 0.70f
    override val bioPodPos = Vec3f(0.96f, 0.011f, 2.52f)
    override val wasteCratePos = Vec3f(0.05f, 0.011f, 3.16f)
    // Distinct Bathroom stations: Toilet & Stainless Floor Drain (sewage dump) vs Vanity Faucet (clean refill)!
    override val drainZoneCenter = Vec3f(4.06f, 0.42f, -0.75f)
    override val drainZoneRadius = 1.05f
    override val faucetZoneCenter = Vec3f(4.20f, 0.90f, 0.65f)
    override val faucetZoneRadius = 0.92f

    // Matches apartment_shell.glb walls, partition doorway at X=2.2 Z=[-1.10..0.10], kitchen, sofa, TV, bath
    override val wallAndFurnitureColliders: List<Aabb2D> = listOf(
        // Perimeter walls
        Aabb2D(-3.5f, 5.1f, -3.45f, -3.20f, "NorthExteriorWall"),
        Aabb2D(-3.45f, -3.20f, -3.45f, 1.75f, "LivingWestWall"),
        Aabb2D(4.80f, 5.1f, -3.45f, 1.75f, "BathEastWall"),
        Aabb2D(-3.45f, -1.40f, 1.50f, 1.75f, "LivingSouthWall"),
        Aabb2D(1.40f, 5.1f, 1.50f, 1.75f, "BathSouthWall"),
        Aabb2D(-1.65f, -1.40f, 1.50f, 3.80f, "FoyerWestWall"),
        Aabb2D(1.40f, 1.65f, 1.50f, 3.80f, "FoyerEastWall"),
        Aabb2D(-1.65f, 1.65f, 3.60f, 3.85f, "FoyerEntryWall"),
        // Living Room <-> Bathroom partition (leaves doorway open at Z in [-1.10..0.10])
        Aabb2D(2.14f, 2.26f, -3.20f, -1.10f, "PartitionNorth"),
        Aabb2D(2.14f, 2.26f, 0.10f, 1.50f, "PartitionSouth"),
        // Fixed interior fixtures & hero furniture
        Aabb2D(-3.20f, -2.40f, -3.15f, -2.20f, "KitchenFridge"),
        Aabb2D(-3.20f, -2.36f, -2.14f, 1.09f, "KitchenCounter"),
        Aabb2D(-2.30f, -1.42f, 1.06f, 1.50f, "MediaConsole"),
        Aabb2D(1.22f, 2.14f, -2.96f, -1.22f, "LivingSofa"),
        Aabb2D(3.72f, 4.78f, -3.08f, -1.35f, "Bathtub"),
        Aabb2D(4.15f, 4.80f, -1.12f, -0.38f, "BathroomToilet"),
        Aabb2D(4.22f, 4.78f, 0.28f, 1.02f, "BathroomSink"),
        Aabb2D(0.64f, 1.32f, 1.62f, 3.44f, "FoyerBioPod"),
        Aabb2D(-0.26f, 0.36f, 2.90f, 3.42f, "FoyerWasteCompactor"),
    )

    // Solid floor-to-ceiling walls/fridge that block aiming rays (low sofa/counter remain shootable over!)
    override val fullHeightWallBlockers: List<Aabb2D> = listOf(
        Aabb2D(2.14f, 2.26f, -3.20f, -1.10f, "PartitionNorth"),
        Aabb2D(2.14f, 2.26f, 0.10f, 1.50f, "PartitionSouth"),
        Aabb2D(-3.20f, -2.40f, -3.15f, -2.20f, "KitchenFridge"),
    )

    // Strictly non-overlapping full-room floor blood surfaces at Y=0.012m (zero stereo VR z-fighting with rug/floor!)
    override val cleanableSurfaces: List<CleanableSurfaceSpec> = listOf(
        CleanableSurfaceSpec(
            id = "living_floor",
            isFloor = true,
            minX = -2.38f,
            maxX = 2.14f,
            yBottom = 0.012f,
            yTop = 0.012f,
            minZ = -3.10f,
            maxZ = 1.50f,
            cols = 3,
            rows = 3,
        ),
        CleanableSurfaceSpec(
            id = "foyer_floor",
            isFloor = true,
            minX = -1.35f,
            maxX = 1.35f,
            yBottom = 0.012f,
            yTop = 0.012f,
            minZ = 1.50f,
            maxZ = 3.50f,
            cols = 1,
            rows = 2,
        ),
        CleanableSurfaceSpec(
            id = "bathroom_floor",
            isFloor = true,
            minX = 2.14f,
            maxX = 4.75f,
            yBottom = 0.012f,
            yTop = 0.012f,
            minZ = -1.35f,
            maxZ = 1.45f,
            cols = 2,
            rows = 2,
        ),
        CleanableSurfaceSpec(
            id = "living_north_wall",
            isFloor = false,
            minX = 0.78f,
            maxX = 2.06f,
            yBottom = 1.02f,
            yTop = 2.14f,
            minZ = -3.182f,
            maxZ = -3.182f,
            cols = 1,
            rows = 1,
        ),
    )
}

/**
 * Episode 2 ("Pier 7 Cold Storage / 码头冷库") 18m x 15m 6-Room Interconnected Cold-Chain Industrial Compound.
 * Matches `warehouse_shell.glb`:
 *   1. South Cargo Dock Foyer (X=[-3.20..3.20], Z=[4.60..8.00])
 *   2. SW Forklift & High-Bay Pallet Maze (X=[-7.80..-1.80], Z=[-1.20..4.60])
 *   3. NW Walk-In -18C Blast Freezer Chamber (X=[-7.80..-1.80], Z=[-6.80..-1.36]) — walkable via Z=-1.28 & X=-1.72 doors!
 *   4. NE Subway-Tile Butcher Processing Room (X=[-1.64..4.40], Z=[-6.80..0.40]) — open via Z=0.48 arch & X=-1.72 door!
 *   5. NE Glass-Walled Supervisor Security Office (X=[4.56..10.20], Z=[-6.80..-0.60]) — open via Z=-0.52 door!
 *   6. SE Staff Locker & Decon Washroom Bay (X=[4.56..10.20], Z=[-0.44..4.60]) — open via X=4.48 PVC door!
 */
class Episode2DockWarehouseAnchorProvider : SurfaceAnchorProvider {
    override val mode: SceneMode = SceneMode.VR_STAGE
    override val playerSpawn = Vec3f(0.0f, 0.0f, 6.75f)
    override val bucketSpawn = Vec3f(-0.95f, 0.0f, 5.25f)
    // Tactile Extraction Bay along Blue Tarp (X=[0.55..2.85], Z=[5.45..7.45]): Cryo Bio-Pod + Waste Compactor!
    override val extractionZoneCenter = Vec3f(2.22f, 0.012f, 6.45f)
    override val extractionZoneRadius = 0.78f
    override val bioPodPos = Vec3f(2.22f, 0.012f, 6.45f)
    override val wasteCratePos = Vec3f(1.02f, 0.012f, 7.05f)
    // Distinct Washroom stations: Stainless Floor Drain (sewage dump) vs Gooseneck Wash Trough Faucet (clean refill)!
    override val drainZoneCenter = Vec3f(8.10f, 0.05f, 3.15f)
    override val drainZoneRadius = 1.05f
    override val faucetZoneCenter = Vec3f(9.05f, 0.90f, 1.77f)
    override val faucetZoneRadius = 1.05f

    override val walkableFloorZones: List<Aabb2D> = listOf(
        Aabb2D(-7.65f, 10.05f, -6.65f, 4.45f, "DockCompound6Rooms"),
        Aabb2D(-3.05f, 3.05f, 4.40f, 7.85f, "DockFoyer"),
    )
    override val furnitureClampBounds: Aabb2D = Aabb2D(-6.45f, 9.35f, -5.85f, 7.35f, "DockFurnBounds")
    override val northWallZ: Float = -6.76f

    override val wallAndFurnitureColliders: List<Aabb2D> = listOf(
        // Perimeter exterior walls
        Aabb2D(-8.05f, 10.45f, -7.05f, -6.80f, "DockNorthWall"),
        Aabb2D(-8.05f, -7.80f, -7.00f, 4.78f, "DockWestWall"),
        Aabb2D(10.20f, 10.45f, -7.00f, 4.78f, "DockEastWall"),
        Aabb2D(-7.98f, -3.20f, 4.60f, 4.82f, "DockSouthWestWall"),
        Aabb2D(3.20f, 10.38f, 4.60f, 4.82f, "DockSouthEastWall"),
        Aabb2D(-3.42f, -3.20f, 4.60f, 8.15f, "DockFoyerWest"),
        Aabb2D(3.20f, 3.42f, 4.60f, 8.15f, "DockFoyerEast"),
        Aabb2D(-3.42f, 3.42f, 8.00f, 8.22f, "DockShutterSouth"),
        // Interior Partition A: Walk-In Blast Freezer South Bulkhead Z=[-1.36..-1.20] (2.0m doorway open X=[-5.70..-3.70])
        Aabb2D(-7.82f, -5.70f, -1.38f, -1.18f, "FreezerSouthWest"),
        Aabb2D(-3.70f, -1.78f, -1.38f, -1.18f, "FreezerSouthEast"),
        // Interior Partition B: Freezer-to-Butcher Divider X=[-1.80..-1.64] (1.9m doorway open Z=[-4.70..-2.80])
        Aabb2D(-1.82f, -1.62f, -6.82f, -4.70f, "FreezerButcherNorth"),
        Aabb2D(-1.82f, -1.62f, -2.80f, 0.42f, "FreezerButcherSouth"),
        // Interior Partition C: Butcher South Screen Wall Z=[0.40..0.56] (2.2m archway open X=[0.20..2.40])
        Aabb2D(-1.82f, 0.20f, 0.38f, 0.58f, "ButcherScreenWest"),
        Aabb2D(2.40f, 4.42f, 0.38f, 0.58f, "ButcherScreenEast"),
        // Interior Partition D: East Main Wing Wall X=[4.40..4.56] (2.0m PVC Washroom doorway open Z=[0.80..2.80])
        Aabb2D(4.38f, 4.58f, -6.82f, 0.80f, "DockPartitionNorth"),
        Aabb2D(4.38f, 4.58f, 2.80f, 4.64f, "DockPartitionSouth"),
        // Interior Partition E: East Office / Washroom Divider Z=[-0.60..-0.44] (1.8m security door open X=[5.40..7.20])
        Aabb2D(4.54f, 5.40f, -0.62f, -0.42f, "OfficeWashDivWest"),
        Aabb2D(7.20f, 10.22f, -0.62f, -0.42f, "OfficeWashDivEast"),
        // Room-by-Room Static Industrial Hero Machinery & Fixtures
        Aabb2D(-0.92f, 1.12f, -4.87f, -3.68f, "ButcherTableWest"),
        Aabb2D(1.83f, 3.67f, -3.12f, -1.93f, "ButcherTableEast"),
        Aabb2D(-5.42f, -3.63f, -4.67f, -3.53f, "FreezerAutopsySlab"),
        Aabb2D(-7.74f, -6.88f, -6.38f, -2.12f, "FreezerColdRacks"),
        Aabb2D(-7.72f, -6.70f, -0.78f, 2.18f, "PalletRackWest"),
        Aabb2D(-4.08f, -2.12f, 1.12f, 2.08f, "PalletRackMazeMid"),
        Aabb2D(-6.22f, -4.16f, 2.76f, 4.00f, "ElectricForklift"),
        Aabb2D(7.64f, 9.98f, -5.18f, -2.62f, "SupervisorDeskAndChair"),
        Aabb2D(7.42f, 9.08f, -1.38f, -0.62f, "FilingCabinets"),
        Aabb2D(5.32f, 6.48f, -6.78f, -6.00f, "CctvServerRack"),
        Aabb2D(9.08f, 10.14f, 0.92f, 2.62f, "WashroomSink"),
        Aabb2D(5.38f, 8.22f, 3.92f, 4.58f, "StaffLockers"),
        Aabb2D(5.72f, 7.92f, 3.06f, 3.54f, "LockerBench"),
        Aabb2D(7.82f, 9.28f, -0.42f, 0.28f, "HazmatCabinet"),
        Aabb2D(-2.98f, -1.62f, 5.42f, 6.88f, "DockWeighScale"),
        Aabb2D(1.62f, 2.72f, 5.45f, 7.45f, "DockBioPod"),
        Aabb2D(0.66f, 1.38f, 6.52f, 7.34f, "DockWasteCompactor"),
    )

    override val fullHeightWallBlockers: List<Aabb2D> = listOf(
        Aabb2D(-7.82f, -5.70f, -1.38f, -1.18f, "FreezerSouthWest"),
        Aabb2D(-3.70f, -1.78f, -1.38f, -1.18f, "FreezerSouthEast"),
        Aabb2D(-1.82f, -1.62f, -6.82f, -4.70f, "FreezerButcherNorth"),
        Aabb2D(-1.82f, -1.62f, -2.80f, 0.42f, "FreezerButcherSouth"),
        Aabb2D(2.40f, 4.42f, 0.38f, 0.58f, "ButcherScreenEast"),
        Aabb2D(4.38f, 4.58f, -6.82f, 0.80f, "DockPartitionNorth"),
        Aabb2D(4.38f, 4.58f, 2.80f, 4.64f, "DockPartitionSouth"),
        Aabb2D(4.54f, 5.40f, -0.62f, -0.42f, "OfficeWashDivWest"),
        Aabb2D(7.20f, 10.22f, -0.62f, -0.42f, "OfficeWashDivEast"),
        Aabb2D(-7.72f, -6.70f, -0.78f, 2.18f, "PalletRackWest"),
        Aabb2D(-4.08f, -2.12f, 1.12f, 2.08f, "PalletRackMazeMid"),
        Aabb2D(-6.22f, -4.90f, 2.76f, 4.00f, "ElectricForkliftCab"),
    )

    override val cleanableSurfaces: List<CleanableSurfaceSpec> = listOf(
        CleanableSurfaceSpec("dock_freezer_floor", true, -6.85f, -1.80f, 0.012f, 0.012f, -6.65f, -1.36f, cols = 2, rows = 2),
        CleanableSurfaceSpec("dock_maze_floor", true, -6.65f, -1.80f, 0.012f, 0.012f, -1.20f, 4.50f, cols = 2, rows = 2),
        CleanableSurfaceSpec("dock_butcher_floor", true, -1.64f, 4.40f, 0.012f, 0.012f, -6.65f, 4.50f, cols = 2, rows = 3),
        CleanableSurfaceSpec("dock_foyer_floor", true, -3.10f, 3.10f, 0.012f, 0.012f, 4.60f, 7.90f, cols = 2, rows = 1),
        CleanableSurfaceSpec("dock_office_floor", true, 4.56f, 10.05f, 0.012f, 0.012f, -6.65f, 4.50f, cols = 2, rows = 3),
        CleanableSurfaceSpec("dock_north_wall", false, -1.40f, 3.60f, 0.95f, 2.55f, -6.76f, -6.76f, cols = 2, rows = 1),
    )
}

/**
 * Episode 3 ("VELVET 88 Skyline Penthouse Club / 云顶黑帮会所") 22m x 18m 7-Room Interconnected Luxury Suite.
 * Matches `penthouse_shell.glb`:
 *   1. South Private Twin-Elevator Vestibule (X=[-3.40..3.60], Z=[5.40..9.60]) + Concierge Podium
 *   2. Grand Skylight Cocktail Atrium & Wine Gallery (X=[-4.40..4.80], Z=[-8.20..5.40]) + Oval Bar & Central Settee
 *   3. NW High-Roller Octagonal Poker Salon (X=[-10.80..-4.56], Z=[-8.20..-0.60])
 *   4. SW Enclosed Onyx Spa & Black-Marble Soaking Suite (X=[-10.80..-4.56], Z=[-0.44..4.40])
 *   5. NE Mob Boss Executive Study & East Gallery (X=[4.96..11.20], Z=[-8.20..-3.80] + Corridor)
 *   6. Far-East Armored Bank-Vault Ante-Chamber (X=[7.60..11.20], Z=[-3.64..-0.20])
 *   7. SE Enclosed Private VIP Velvet Champagne Suite (X=[4.96..11.20], Z=[-0.04..4.80])
 */
class Episode3PenthouseClubAnchorProvider : SurfaceAnchorProvider {
    override val mode: SceneMode = SceneMode.VR_STAGE
    override val playerSpawn = Vec3f(0.10f, 0.0f, 7.95f)
    override val bucketSpawn = Vec3f(-0.95f, 0.0f, 5.55f)
    // Tactile Extraction Bay along Elevator Lobby Blue Tarp (X=[0.85..3.15], Z=[6.40..8.55]): Cryo Bio-Pod + Compactor!
    override val extractionZoneCenter = Vec3f(2.58f, 0.012f, 7.48f)
    override val extractionZoneRadius = 0.80f
    override val bioPodPos = Vec3f(2.58f, 0.012f, 7.48f)
    override val wasteCratePos = Vec3f(1.32f, 0.012f, 8.08f)
    // Distinct Onyx Spa stations: Brushed-Brass Spa Floor Drain (sewage dump) vs Onyx Vanity Faucet (clean refill)!
    override val drainZoneCenter = Vec3f(-7.25f, 0.05f, 2.35f)
    override val drainZoneRadius = 1.05f
    override val faucetZoneCenter = Vec3f(-9.45f, 0.90f, 2.60f)
    override val faucetZoneRadius = 1.10f

    override val walkableFloorZones: List<Aabb2D> = listOf(
        Aabb2D(-4.25f, 4.65f, -8.00f, 5.25f, "ClubAtrium"),
        Aabb2D(-10.60f, -4.55f, -8.00f, 4.25f, "ClubWestSuites"),
        Aabb2D(4.95f, 11.00f, -8.00f, 4.65f, "ClubEastSuites"),
        Aabb2D(-3.25f, 3.45f, 5.20f, 9.40f, "ClubElevatorLobby"),
    )
    override val furnitureClampBounds: Aabb2D = Aabb2D(-9.95f, 10.25f, -7.45f, 8.85f, "ClubFurnBounds")
    override val northWallZ: Float = -8.14f

    override val wallAndFurnitureColliders: List<Aabb2D> = listOf(
        // Perimeter exterior walls
        Aabb2D(-11.05f, 11.45f, -8.42f, -8.18f, "ClubNorthWall"),
        Aabb2D(-11.05f, -10.80f, -8.35f, 4.55f, "ClubWestWall"),
        Aabb2D(11.20f, 11.45f, -8.35f, 4.95f, "ClubEastWall"),
        Aabb2D(-10.98f, -4.40f, 4.40f, 4.62f, "ClubVipSouthWall"),
        Aabb2D(4.80f, 11.38f, 4.80f, 5.02f, "ClubOfficeSouthWall"),
        Aabb2D(-4.56f, -3.40f, 5.40f, 5.62f, "ClubLoungeSW"),
        Aabb2D(3.60f, 4.96f, 5.40f, 5.62f, "ClubLoungeSE"),
        Aabb2D(-3.62f, -3.40f, 5.40f, 9.75f, "ClubFoyerWest"),
        Aabb2D(3.60f, 3.82f, 5.40f, 9.75f, "ClubFoyerEast"),
        Aabb2D(-3.62f, 3.82f, 9.60f, 9.82f, "ClubElevatorSouth"),
        // Interior Partition A: West Atrium Divider X=[-4.56..-4.40] (Poker Door Z=[-4.80..-2.20], Spa Door Z=[1.30..3.10])
        Aabb2D(-4.58f, -4.38f, -8.22f, -4.80f, "WestPartNorth"),
        Aabb2D(-4.58f, -4.38f, -2.20f, 1.30f, "WestPartMid"),
        Aabb2D(-4.58f, -4.38f, 3.10f, 5.45f, "WestPartSouth"),
        // Interior Partition B: Poker / SW Onyx Spa Private Wall Z=[-0.60..-0.44] (Spa Door open X=[-7.60..-5.70])
        Aabb2D(-10.82f, -7.60f, -0.62f, -0.42f, "PokerSpaDivWest"),
        Aabb2D(-5.70f, -4.54f, -0.62f, -0.42f, "PokerSpaDivEast"),
        // Interior Partition C: East Atrium Glass & VIP Wall X=[4.80..4.96] (Boss Door Z=[-2.60..-0.40], VIP Door Z=[1.60..3.60])
        Aabb2D(4.78f, 4.98f, -8.22f, -2.60f, "EastPartNorth"),
        Aabb2D(4.78f, 4.98f, -0.40f, 1.60f, "EastPartMid"),
        Aabb2D(4.78f, 4.98f, 3.60f, 5.45f, "EastPartSouth"),
        // Interior Partition D: East Boss Wing / SE VIP Private Wall Z=[-0.20..-0.04] (VIP Door open X=[5.40..7.20])
        Aabb2D(4.94f, 5.40f, -0.22f, -0.02f, "BossVipDivWest"),
        Aabb2D(7.20f, 11.22f, -0.22f, -0.02f, "BossVipDivEast"),
        // Interior Partition E: Far-East Armored Bank-Vault Ante-Chamber Enclosure (Portal open Z=[-2.90..-1.10])
        Aabb2D(7.42f, 7.62f, -3.82f, -2.90f, "VaultPortalNorth"),
        Aabb2D(7.42f, 7.62f, -1.10f, -0.18f, "VaultPortalSouth"),
        Aabb2D(7.60f, 11.22f, -3.82f, -3.62f, "VaultNorthGlass"),
        // 6 Grand Fluted Structural Marble Colonnade Pillars
        Aabb2D(-3.90f, -3.30f, -6.10f, -5.50f, "ColNW"),
        Aabb2D(3.70f, 4.30f, -6.10f, -5.50f, "ColNE"),
        Aabb2D(-3.90f, -3.30f, -1.10f, -0.50f, "ColMidW"),
        Aabb2D(3.70f, 4.30f, -1.10f, -0.50f, "ColMidE"),
        Aabb2D(-3.90f, -3.30f, 3.70f, 4.30f, "ColSW"),
        Aabb2D(3.70f, 4.30f, 3.70f, 4.30f, "ColSE"),
        // Static Exquisite 7-Room Luxury Hero Furniture
        Aabb2D(-2.32f, 2.72f, -3.45f, -1.65f, "OvalCocktailBar"),
        Aabb2D(-3.82f, -2.68f, -8.14f, -7.50f, "WineTowerWest"),
        Aabb2D(3.08f, 4.22f, -8.14f, -7.50f, "WineTowerEast"),
        Aabb2D(-1.38f, 1.78f, 2.45f, 3.56f, "AtriumVelvetSettee"),
        Aabb2D(-3.18f, -2.12f, 6.78f, 7.72f, "ConciergePodium"),
        Aabb2D(-8.90f, -6.10f, -5.55f, -2.75f, "OctagonalPokerTable"),
        Aabb2D(-10.72f, -9.84f, -6.74f, -4.16f, "CigarCredenza"),
        Aabb2D(-10.72f, -9.52f, 1.42f, 3.78f, "OnyxSpaVanity"),
        Aabb2D(-7.62f, -5.28f, 3.04f, 4.28f, "MarbleSoakingTub"),
        Aabb2D(-9.18f, -7.92f, -0.16f, 0.46f, "WalnutSpaBench"),
        Aabb2D(8.68f, 10.72f, -7.24f, -4.76f, "BossDeskAndChair"),
        Aabb2D(5.62f, 7.74f, -8.12f, -7.50f, "ExecutiveBookcase"),
        Aabb2D(10.50f, 11.20f, -3.18f, -0.82f, "BankVaultDoor"),
        Aabb2D(8.28f, 9.62f, -1.08f, -0.32f, "VaultBriefcaseTable"),
        Aabb2D(6.20f, 10.98f, 3.58f, 4.58f, "VelvetBanquetteS"),
        Aabb2D(10.02f, 10.98f, 1.52f, 3.60f, "VelvetBanquetteE"),
        Aabb2D(7.08f, 8.92f, 2.12f, 3.18f, "VipChampagneTable"),
        Aabb2D(1.96f, 3.06f, 6.45f, 8.48f, "ClubBioPod"),
        Aabb2D(0.96f, 1.68f, 7.56f, 8.36f, "ClubWasteCompactor"),
    )

    override val fullHeightWallBlockers: List<Aabb2D> = listOf(
        Aabb2D(-4.58f, -4.38f, -8.22f, -4.80f, "WestPartNorth"),
        Aabb2D(-4.58f, -4.38f, -2.20f, 1.30f, "WestPartMid"),
        Aabb2D(-4.58f, -4.38f, 3.10f, 5.45f, "WestPartSouth"),
        Aabb2D(-10.82f, -7.60f, -0.62f, -0.42f, "PokerSpaDivWest"),
        Aabb2D(-5.70f, -4.54f, -0.62f, -0.42f, "PokerSpaDivEast"),
        Aabb2D(4.78f, 4.98f, -8.22f, -2.60f, "EastPartNorth"),
        Aabb2D(4.78f, 4.98f, -0.40f, 1.60f, "EastPartMid"),
        Aabb2D(4.78f, 4.98f, 3.60f, 5.45f, "EastPartSouth"),
        Aabb2D(4.94f, 5.40f, -0.22f, -0.02f, "BossVipDivWest"),
        Aabb2D(7.20f, 11.22f, -0.22f, -0.02f, "BossVipDivEast"),
        Aabb2D(7.42f, 7.62f, -3.82f, -2.90f, "VaultPortalNorth"),
        Aabb2D(7.42f, 7.62f, -1.10f, -0.18f, "VaultPortalSouth"),
        Aabb2D(7.60f, 11.22f, -3.82f, -3.62f, "VaultNorthGlass"),
    )

    override val cleanableSurfaces: List<CleanableSurfaceSpec> = listOf(
        CleanableSurfaceSpec("club_lounge_floor", true, -4.40f, 4.80f, 0.012f, 0.012f, -8.00f, 5.40f, cols = 4, rows = 4),
        CleanableSurfaceSpec("club_foyer_floor", true, -3.30f, 3.50f, 0.012f, 0.012f, 5.40f, 9.50f, cols = 2, rows = 1),
        CleanableSurfaceSpec("club_poker_floor", true, -10.60f, -4.56f, 0.012f, 0.012f, -8.00f, -0.62f, cols = 2, rows = 2),
        CleanableSurfaceSpec("club_spa_floor", true, -10.60f, -4.56f, 0.012f, 0.012f, -0.42f, 4.30f, cols = 2, rows = 2),
        CleanableSurfaceSpec("club_boss_floor", true, 4.96f, 11.00f, 0.012f, 0.012f, -8.00f, -0.22f, cols = 2, rows = 2),
        CleanableSurfaceSpec("club_vip_floor", true, 4.96f, 11.00f, 0.012f, 0.012f, -0.02f, 4.65f, cols = 2, rows = 2),
        CleanableSurfaceSpec("club_bar_wall", false, -2.20f, 2.60f, 1.00f, 2.65f, -8.14f, -8.14f, cols = 2, rows = 1),
    )
}

/**
 * Episode 4: Line-9 Midnight Subway Station & Twin Walkable Interconnected Metro Cars (22m x 11.4m):
 * - Zone 1: South Concourse Turnstile Foyer (X[-3.4..+3.4], Z[+2.35..+5.80])
 * - Zone 2: Underground Metro Platform (X[-10.8..+10.8], Z[-1.10..+2.35]) with 4 open PSD sliding doors
 * - Zone 3: Subway Car A (X[-9.65..-0.45], Z[-4.05..-1.22])
 * - Zone 4: Accordion Inter-Car Gangway (X[-0.45..+0.45], Z[-3.25..-1.98])
 * - Zone 5: Subway Car B & Driver Cab (X[+0.45..+9.65], Z[-4.05..-1.22])
 */
class Episode4MidnightSubwayAnchorProvider : SurfaceAnchorProvider {
    override val mode: SceneMode = SceneMode.VR_STAGE
    override val playerSpawn = Vec3f(0.0f, 0.0f, 4.45f)
    override val bucketSpawn = Vec3f(-1.15f, 0.0f, 3.65f)
    // Tactile Extraction Bay along SE Concourse (clear of turnstile path X[-1.45..1.45] & Concourse Sink X[2.8..3.4]!)
    override val extractionZoneCenter = Vec3f(1.85f, 0.0f, 4.65f)
    override val extractionZoneRadius = 0.78f
    override val bioPodPos = Vec3f(1.85f, 0.0f, 4.46f)
    override val wasteCratePos = Vec3f(0.42f, 0.0f, 5.32f)
    // Distinct Concourse Utility stations: Recessed Floor Drain (sewage dump) vs Staff Sink Faucet (clean refill)!
    override val drainZoneCenter = Vec3f(2.62f, 0.05f, 3.85f)
    override val drainZoneRadius = 0.95f
    override val faucetZoneCenter = Vec3f(3.02f, 0.90f, 4.15f)
    override val faucetZoneRadius = 1.05f
    override val northWallZ: Float = -4.05f

    override val walkableFloorZones: List<Aabb2D> = listOf(
        Aabb2D(-3.36f, 3.36f, 2.30f, 5.74f, "SubwayConcourse"),
        Aabb2D(-10.76f, 10.76f, -1.16f, 2.34f, "SubwayPlatform"),
        Aabb2D(-9.54f, -0.45f, -3.52f, -1.14f, "SubwayCarA"),
        Aabb2D(-0.55f, 0.55f, -3.20f, -2.02f, "SubwayGangway"),
        Aabb2D(0.45f, 8.86f, -3.52f, -1.14f, "SubwayCarB"),
    )

    override val furnitureClampBounds: Aabb2D = Aabb2D(-10.45f, 9.20f, -3.40f, 5.50f, "SubwayFurnBounds")

    override val wallAndFurnitureColliders: List<Aabb2D> = listOf(
        // Outer Station & Train Boundary Walls
        Aabb2D(-11.15f, -10.78f, -1.20f, 2.65f, "PlatWestWall"),
        Aabb2D(10.78f, 11.15f, -1.20f, 2.65f, "PlatEastWall"),
        Aabb2D(-11.00f, -3.40f, 2.35f, 2.62f, "PlatSouthWestWall"),
        Aabb2D(3.40f, 11.00f, 2.35f, 2.62f, "PlatSouthEastWall"),
        Aabb2D(-3.65f, -3.38f, 2.35f, 5.90f, "ConcourseWestWall"),
        Aabb2D(3.38f, 3.65f, 2.35f, 5.90f, "ConcourseEastWall"),
        Aabb2D(-3.65f, 3.65f, 5.76f, 6.05f, "ConcourseSouthWall"),
        // Turnstile Wings (leaving wide 2.9m central walkthrough X[-1.45..+1.45]!)
        Aabb2D(-3.40f, -1.42f, 2.02f, 2.74f, "TurnstileWest"),
        Aabb2D(1.42f, 3.40f, 2.02f, 2.74f, "TurnstileEast"),
        // Platform Screen Doors & Subway Car South Walls (strictly closed between the 4 open 1.8m doors!)
        Aabb2D(-10.85f, -7.58f, -1.28f, -1.06f, "PsdWall1"),
        Aabb2D(-5.82f, -2.78f, -1.28f, -1.06f, "PsdWall2"),
        Aabb2D(-1.02f, 1.02f, -1.28f, -1.06f, "PsdWallCenter"),
        Aabb2D(2.78f, 5.82f, -1.28f, -1.06f, "PsdWall4"),
        Aabb2D(7.58f, 10.85f, -1.28f, -1.06f, "PsdWall5"),
        // Subway Car Outer Caps & Inner Gangway Bulkheads
        Aabb2D(-9.76f, -9.55f, -4.16f, -1.16f, "CarAWestCap"),
        Aabb2D(9.55f, 9.76f, -4.16f, -1.16f, "CarBEastCap"),
        Aabb2D(-0.52f, 0.52f, -4.16f, -3.20f, "GangwayNorthWall"),
        Aabb2D(-0.52f, 0.52f, -2.02f, -1.16f, "GangwaySouthWall"),
        // Longitudinal North Train Bench Seats & Car B Driver Control Console
        Aabb2D(-9.65f, -0.45f, -4.16f, -3.52f, "CarANorthBench"),
        Aabb2D(0.45f, 8.88f, -4.16f, -3.52f, "CarBNorthBench"),
        Aabb2D(8.86f, 9.60f, -3.98f, -1.34f, "CarBDriverConsole"),
        // 3 Structural Platform Columns
        Aabb2D(-8.44f, -7.96f, 1.21f, 1.69f, "SubwayColWW"),
        Aabb2D(-3.64f, -3.16f, 1.21f, 1.69f, "SubwayColWC"),
        Aabb2D(3.16f, 3.64f, 1.21f, 1.69f, "SubwayColEC"),
        Aabb2D(7.96f, 8.44f, 1.21f, 1.69f, "SubwayColEE"),
        // Platform Steel Waiting Benches & Ticket Vending Machines & Staff Sink
        Aabb2D(-6.06f, -3.94f, 1.76f, 2.30f, "PlatBenchW"),
        Aabb2D(3.94f, 6.06f, 1.76f, 2.30f, "PlatBenchE"),
        Aabb2D(-10.80f, -10.10f, 0.18f, 1.58f, "VendingPlatW"),
        Aabb2D(-3.40f, -2.76f, 3.22f, 4.48f, "VendingConcourse"),
        Aabb2D(2.80f, 3.40f, 3.70f, 4.60f, "ConcourseSink"),
        Aabb2D(1.22f, 2.32f, 3.62f, 5.64f, "SubwayBioPod"),
        Aabb2D(0.06f, 0.78f, 4.80f, 5.60f, "SubwayWasteCompactor"),
    )

    override val fullHeightWallBlockers: List<Aabb2D> = listOf(
        Aabb2D(-11.00f, -3.40f, 2.35f, 2.62f, "PlatSouthWestWall"),
        Aabb2D(3.40f, 11.00f, 2.35f, 2.62f, "PlatSouthEastWall"),
        Aabb2D(-10.85f, -7.58f, -1.28f, -1.06f, "PsdWall1"),
        Aabb2D(-5.82f, -2.78f, -1.28f, -1.06f, "PsdWall2"),
        Aabb2D(-1.02f, 1.02f, -1.28f, -1.06f, "PsdWallCenter"),
        Aabb2D(2.78f, 5.82f, -1.28f, -1.06f, "PsdWall4"),
        Aabb2D(7.58f, 10.85f, -1.28f, -1.06f, "PsdWall5"),
        Aabb2D(-0.52f, 0.52f, -4.16f, -3.20f, "GangwayNorthWall"),
        Aabb2D(-0.52f, 0.52f, -2.02f, -1.16f, "GangwaySouthWall"),
        Aabb2D(-8.44f, -7.96f, 1.21f, 1.69f, "SubwayColWW"),
        Aabb2D(-3.64f, -3.16f, 1.21f, 1.69f, "SubwayColWC"),
        Aabb2D(3.16f, 3.64f, 1.21f, 1.69f, "SubwayColEC"),
        Aabb2D(7.96f, 8.44f, 1.21f, 1.69f, "SubwayColEE"),
    )

    override val cleanableSurfaces: List<CleanableSurfaceSpec> = listOf(
        CleanableSurfaceSpec("subway_concourse_floor", true, -2.70f, 2.75f, 0.012f, 0.012f, 2.35f, 5.65f, cols = 2, rows = 1),
        CleanableSurfaceSpec("subway_platform_floor", true, -10.05f, 10.45f, 0.012f, 0.012f, -0.82f, 2.28f, cols = 5, rows = 2),
        CleanableSurfaceSpec("subway_car_a_floor", true, -9.45f, -0.45f, 0.012f, 0.012f, -3.50f, -1.26f, cols = 3, rows = 1),
        CleanableSurfaceSpec("subway_car_b_floor", true, 0.45f, 8.84f, 0.012f, 0.012f, -3.50f, -1.26f, cols = 3, rows = 1),
        CleanableSurfaceSpec("subway_car_b_wall", false, 3.60f, 6.80f, 0.96f, 2.02f, -4.00f, -4.00f, cols = 2, rows = 1),
    )
}

object EpisodeAnchorFactory {
    fun forEpisode(episodeId: String): SurfaceAnchorProvider = when (episodeId) {
        "ep2_dock_cold_storage" -> Episode2DockWarehouseAnchorProvider()
        "ep3_penthouse_club" -> Episode3PenthouseClubAnchorProvider()
        "ep4_midnight_subway" -> Episode4MidnightSubwayAnchorProvider()
        else -> VrApartmentAnchorProvider()
    }
}

/**
 * Clean seam reserved for Mode 2 (MR / VST Passthrough):
 * anchors stain surfaces & props onto `MeshTrackingManager` / `WorldTrackingManager` real planes
 * and switches `StageStyle.Mixed` + `AmbientOrientationMode.POSITION_AND_ORIENTATION`.
 */
class MrPassthroughAnchorProvider : SurfaceAnchorProvider {
    override val mode: SceneMode = SceneMode.MR_PASSTHROUGH
    override val playerSpawn = Vec3f(0.0f, 0.0f, 0.0f)
    override val bucketSpawn = Vec3f(-0.6f, 0.0f, -0.9f)
    override val extractionZoneCenter = Vec3f(0.9f, 0.0f, -1.2f)
    override val extractionZoneRadius = 0.65f
    override val faucetZoneCenter = Vec3f(1.5f, 0.85f, -1.5f)
    override val faucetZoneRadius = 0.75f
    override val wallAndFurnitureColliders: List<Aabb2D> = emptyList()
    override val fullHeightWallBlockers: List<Aabb2D> = emptyList()
    override val cleanableSurfaces: List<CleanableSurfaceSpec> = emptyList()
}
