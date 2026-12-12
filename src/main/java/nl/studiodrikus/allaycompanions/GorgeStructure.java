package nl.studiodrikus.allaycompanions;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;

import java.util.Optional;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * The quest site in a Verdon gorge (the gorge and its massif themselves are terrain, see Verdon): the Wizard's ice
 * cave in the snowy top of the peak beside the gorge, behind a magic wall, a ledge with the fallen baby vulture on the other wall, and the vulture nest on the
 * rim above it. As a structure, /locate finds it: /locate structure allay_companions:verdon_gorge.
 */
public final class GorgeStructure extends Structure {
    public static final MapCodec<GorgeStructure> CODEC = simpleCodec(GorgeStructure::new);
    public static StructureType<GorgeStructure> TYPE;
    public static StructurePieceType PIECE;
    /** From the config at start-up: false = no Verdon massifs and gorges in new terrain (e.g. a world that should stay as it is). */
    public static volatile boolean ENABLED = true;
    /** Quest sites found while chunks generate, for the server thread to pick up. */
    public static final ConcurrentLinkedQueue<Object[]> NEW_SITES = new ConcurrentLinkedQueue<>();
    static final int SPACING = 2;
    static volatile int DEBUG = 0, DX, DZ;                       // must match the structure_set

    GorgeStructure(StructureSettings s) { super(s); }

    static void register() {
        TYPE = Registry.register(BuiltInRegistries.STRUCTURE_TYPE, Identifier.fromNamespaceAndPath("allay_companions", "verdon_gorge"), () -> CODEC);
        PIECE = Registry.register(BuiltInRegistries.STRUCTURE_PIECE, Identifier.fromNamespaceAndPath("allay_companions", "verdon_gorge"),
                (StructurePieceType.ContextlessType) Piece::new);
    }

    @Override public StructureType<?> type() { return TYPE; }

    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext ctx) {
        if (!ENABLED) return Optional.empty();
        Verdon v = Verdon.of(ctx.randomState());
        ChunkPos cp = ctx.chunkPos();
        if (v == null) return Optional.empty();
        int rx = Math.floorDiv(cp.x(), SPACING) * SPACING, rz = Math.floorDiv(cp.z(), SPACING) * SPACING;
        try { return site(ctx, v, rx, rz); }
        catch (Exception e) { AllayCompanions.LOG.error("Allay Companions: could not place a gorge quest site", e); return Optional.empty(); }
    }

    Optional<GenerationStub> site(GenerationContext ctx, Verdon v, int rx, int rz) {
        for (Verdon.Massif m : v.sitesIn(rx * 16, rz * 16, (rx + SPACING) * 16 - 1, (rz + SPACING) * 16 - 1)) {
            Piece p = piece(v, m, ctx.heightAccessor().getMinY(), ctx.heightAccessor().getMaxY());
            return Optional.of(new GenerationStub(new BlockPos((p.sx + p.lx) / 2, v.sea, (p.sz + p.lz) / 2), b -> b.addPiece(p)));
        }
        return Optional.empty();
    }

    /** The quest site of a massif (worked out once; the same for every chunk that holds a part of it). */
    static Piece piece(Verdon v, Verdon.Massif m, int minY, int maxY) {
        Piece p = m.sitePiece;
        if (p != null) return p;
        synchronized (m) {
            if (m.sitePiece != null) return m.sitePiece;
            int i = m.site, sx = (int) Math.round(m.sx), sz = (int) Math.round(m.sz);
            // the Wizard's lair: an ice cave in the snowy top of the peak beside the site, square to the world
            double[] pk = m.peaks[0];
            int lx = (int) Math.round(pk[0]), lz = (int) Math.round(pk[1]);
            double ax = lx - sx, az = lz - sz;
            int dnx = Math.abs(ax) >= Math.abs(az) ? (int) Math.signum(ax) : 0, dnz = dnx == 0 ? (int) Math.signum(az) : 0;
            int R = Quest.LAIR_R, top = Integer.MAX_VALUE;
            for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) top = Math.min(top, v.surfaceAt(lx + a * (R + 2), lz + b * (R + 2)));
            int y0 = top - 11;
            // the tunnel runs from the cave towards the gorge until it comes out on the mountainside
            int tl = R + 4;
            while (tl < 100 && v.surfaceAt(lx - dnx * tl, lz - dnz * tl) > y0 + 3) tl++;
            p = new Piece(sx, sz, m.nx, m.nz, v.floor, v.sea, m.wb[i], m.sl[i], (int) m.siteSurf, lx, y0, lz, dnx, dnz, tl, minY, maxY);
            p.diag = m.style >= 2;
            if (p.diag) {
                // find the real wall at the ledge's height with the canyon's own carving (bends and terraces included)
                int ly2 = v.floor + 20;
                for (int s2 = 3; s2 <= 70; s2++) {
                    double wx = sx - m.nx * s2, wz = sz - m.nz * s2;
                    double[] q = Verdon.near(m, wx, wz);
                    if (q == null || (v.carve(m, q, (int) Math.round(wx), ly2, (int) Math.round(wz)) > 0 && ly2 + 3 < v.carveTop(m, q, wx, wz))) { p.dlw = s2; break; }
                }
            }
            int[] np = p.nestXZ();
            p.ny = v.surfaceAt(np[0], np[1]) + 1;                 // the same in every chunk, whatever trees or snow come later
            AllayCompanions.LOG.info("Allay Companions: gorge quest site at {} {}, the Wizard's lair at {} {} {} (tunnel {})", sx, sz, lx, y0, lz, tl);
            m.sitePiece = p;
            return p;
        }
    }

    public static final class Piece extends StructurePiece {
        final int sx, sz, floor, sea, surf, lx, ly, lz, dnx, dnz, tl; final double nxf, nzf, wb, sl;
        int ny = Integer.MIN_VALUE;                                   // floor of the nest's hollow (worked out from the terrain itself)
        boolean diag;                                                 // canyons since 1.1: the ledge follows the wall's real direction (also diagonal)
        int dlw;                                                      // canyons since 1.1: how far the real wall is at the ledge's height (0: unknown)

        Piece(int sx, int sz, double nx, double nz, int floor, int sea, double wb, double sl, int surf, int lx, int ly, int lz, int dnx, int dnz, int tl, int minY, int maxY) {
            super(PIECE, 0, new BoundingBox(Math.min(sx, lx) - 60, minY, Math.min(sz, lz) - 60, Math.max(sx, lx) + 60, maxY, Math.max(sz, lz) + 60));
            this.sx = sx; this.sz = sz; this.nxf = nx; this.nzf = nz; this.floor = floor; this.sea = sea; this.wb = wb; this.sl = sl; this.surf = surf;
            this.lx = lx; this.ly = ly; this.lz = lz; this.dnx = dnx; this.dnz = dnz; this.tl = tl;
        }
        Piece(CompoundTag t) {
            super(PIECE, t);
            sx = t.getIntOr("sx", 0); sz = t.getIntOr("sz", 0); floor = t.getIntOr("floor", 58); sea = t.getIntOr("sea", 63); surf = t.getIntOr("surf", 150);
            nxf = t.getFloatOr("nx", 0); nzf = t.getFloatOr("nz", 1); wb = t.getFloatOr("wb", 5.5f); sl = t.getFloatOr("sl", 0.21f);
            lx = t.getIntOr("lx", 0); ly = t.getIntOr("ly", 150); lz = t.getIntOr("lz", 0); dnx = t.getIntOr("dnx", 0); dnz = t.getIntOr("dnz", 1); tl = t.getIntOr("tl", 20);
            ny = t.getIntOr("ny", Integer.MIN_VALUE);
            diag = t.getIntOr("dg", 0) == 1;
            dlw = t.getIntOr("dw", 0);
        }
        @Override protected void addAdditionalSaveData(StructurePieceSerializationContext ctx, CompoundTag t) {
            t.putInt("sx", sx); t.putInt("sz", sz); t.putInt("floor", floor); t.putInt("sea", sea); t.putInt("surf", surf);
            t.putFloat("nx", (float) nxf); t.putFloat("nz", (float) nzf); t.putFloat("wb", (float) wb); t.putFloat("sl", (float) sl);
            t.putInt("lx", lx); t.putInt("ly", ly); t.putInt("lz", lz); t.putInt("dnx", dnx); t.putInt("dnz", dnz); t.putInt("tl", tl);
            if (ny != Integer.MIN_VALUE) t.putInt("ny", ny);
            if (diag) t.putInt("dg", 1);
            if (dlw > 0) t.putInt("dw", dlw);
        }

        /** The column at distance s from the river, toward the ledge's wall: along an axis (first canyons) or along the real normal. */
        int[] wallAt(int s) {
            if (diag) return new int[]{(int) Math.round(sx - nxf * s), (int) Math.round(sz - nzf * s)};
            int gnx = Math.abs(nxf) >= Math.abs(nzf) ? (int) Math.signum(nxf) : 0, gnz = gnx == 0 ? (int) Math.signum(nzf) : 0;
            return new int[]{sx - gnx * s, sz - gnz * s};
        }

        int[] nestXZ() {
            int gnx = Math.abs(nxf) >= Math.abs(nzf) ? (int) Math.signum(nxf) : 0, gnz = gnx == 0 ? (int) Math.signum(nzf) : 0;
            int dn = (int) Math.round(halfAt(surf) + 7);
            return new int[]{sx - gnx * dn, sz - gnz * dn};
        }

        /** What the quest needs to know about this site (nest height is found later, when a player first comes). */
        Object[] siteInfo(String dim) {
            int R = Quest.LAIR_R, y0 = ly;
            int gnx = Math.abs(nxf) >= Math.abs(nzf) ? (int) Math.signum(nxf) : 0, gnz = gnx == 0 ? (int) Math.signum(nzf) : 0;
            int ledgeY = floor + 20, dl = dlw > 0 ? dlw : (int) Math.floor(halfAt(ledgeY));
            int[] lb = wallAt(dl - 1); int bx = lb[0], bz = lb[1];
            int[] np = nestXZ(); int nxp = np[0], nzp = np[1];
            int es = Math.max(R + 2, tl - 2), ex = lx - dnx * es, ez = lz - dnz * es;
            return new Object[]{dim, new BlockPos(nxp, ny != Integer.MIN_VALUE ? ny : -999, nzp), new BlockPos(bx, ledgeY + 1, bz), new BlockPos(lx, y0, lz), new BlockPos(ex, y0, ez), new BlockPos(sx, floor, sz), dnx, dnz};
        }

        void set(WorldGenLevel lv, BoundingBox bb, int x, int y, int z, BlockState st) {
            if (bb.isInside(x, y, z)) lv.setBlock(new BlockPos(x, y, z), st, 2);
        }
        double halfAt(double y) { return wb + Math.max(0, y - floor) * sl; }

        @Override
        public void postProcess(WorldGenLevel lv, StructureManager sm, ChunkGenerator gen, RandomSource rnd, BoundingBox bb, ChunkPos cp, BlockPos pivot) {
            int R = Quest.LAIR_R, y0 = ly;
            int px = -dnz, pz = dnx;                                     // across the tunnel
            // ---- the Wizard's lair: an ice cave inside the snowy top of the peak
            for (int x = lx - R - 1; x <= lx + R + 1; x++) for (int z = lz - R - 1; z <= lz + R + 1; z++) for (int y = y0 - 1; y <= y0 + 7; y++) {
                boolean shell = x == lx - R - 1 || x == lx + R + 1 || z == lz - R - 1 || z == lz + R + 1 || y == y0 + 7;
                if (y == y0 - 1) set(lv, bb, x, y, z, ((x + z) & 3) == 0 ? Blocks.PACKED_ICE.defaultBlockState() : Blocks.SNOW_BLOCK.defaultBlockState());   // a snow floor you can stand on, ice only in streaks
                else if (shell) set(lv, bb, x, y, z, Blocks.PACKED_ICE.defaultBlockState());
                else set(lv, bb, x, y, z, Blocks.AIR.defaultBlockState());
            }
            set(lv, bb, lx, y0 - 1, lz, Blocks.LODESTONE.defaultBlockState());
            for (int[] k : new int[][]{{-6, -6}, {6, -6}, {-6, 6}, {6, 6}, {0, -6}, {0, 6}, {-6, 0}, {6, 0}, {-3, -3}, {3, 3}, {-3, 3}, {3, -3}})   // lit all round: no dark corners for creepers
                set(lv, bb, lx + k[0], y0 + 5, lz + k[1], Blocks.SOUL_LANTERN.defaultBlockState().setValue(net.minecraft.world.level.block.LanternBlock.HANGING, true));
            // the tunnel out to the mountainside, sealed near its mouth by a magic wall of crying obsidian
            for (int s = R + 1; s <= tl + 1; s++) for (int w = -1; w <= 1; w++) {
                int qx = lx - dnx * s + px * w, qz = lz - dnz * s + pz * w;
                set(lv, bb, qx, y0 - 1, qz, Blocks.PACKED_ICE.defaultBlockState());
                for (int y = y0; y <= y0 + 2; y++) set(lv, bb, qx, y, qz, Blocks.AIR.defaultBlockState());
            }
            int es = Math.max(R + 2, tl - 2), ex = lx - dnx * es, ez = lz - dnz * es;
            for (int w = -1; w <= 1; w++) for (int y = y0; y <= y0 + 2; y++)
                set(lv, bb, ex + px * w, y, ez + pz * w, Blocks.CRYING_OBSIDIAN.defaultBlockState());
            // the cages along the back wall (the allays are added when a player first comes near)
            for (int i = -1; i <= 1; i++) {
                int kx = lx + dnx * (R - 2) - dnz * i * 4, kz = lz + dnz * (R - 2) + dnx * i * 4;
                for (int x = kx - 1; x <= kx + 1; x++) for (int z = kz - 1; z <= kz + 1; z++) for (int y = y0; y <= y0 + 2; y++)
                    if (!(x == kx && z == kz && y < y0 + 2)) set(lv, bb, x, y, z, Blocks.IRON_BARS.defaultBlockState());
            }
            // the ledge and the nest are on the wall across from the lair's peak
            int gnx = Math.abs(nxf) >= Math.abs(nzf) ? (int) Math.signum(nxf) : 0, gnz = gnx == 0 ? (int) Math.signum(nzf) : 0;
            int gpx = -gnz, gpz = gnx;
            // ---- the ledge with the fallen baby: one block of the wall's own rock jutting out, about 20 blocks above the river
            int ledgeY = floor + 20;
            int dl = dlw > 0 ? dlw : (int) Math.floor(halfAt(ledgeY));
            int[] lb = wallAt(dl - 1); int bx = lb[0], bz = lb[1];
            if (bb.isInside(bx, ledgeY, bz)) {
                BlockState rock = Blocks.STONE.defaultBlockState();
                for (int s = dl + 1; s <= dl + 4; s++) {                       // the rock the wall is made of here
                    int[] c = wallAt(s);
                    BlockState w = lv.getBlockState(new BlockPos(c[0], ledgeY, c[1]));
                    if (w.isSolidRender() && !w.hasBlockEntity() && !w.is(net.minecraft.tags.BlockTags.DIRT) && !w.is(net.minecraft.tags.BlockTags.SAND)
                            && !w.is(Blocks.GRAVEL) && !w.is(net.minecraft.tags.BlockTags.LEAVES)) { rock = w; break; }   // rock only, never a lump of dirt
                }
                for (int s = dl; s <= dl + 2; s++) {                           // the wall behind it is solid, so it is part of the cliff
                    int[] c = wallAt(s);
                    for (int y = ledgeY - 1; y <= ledgeY; y++) {
                        BlockPos wp = new BlockPos(c[0], y, c[1]);
                        set(lv, bb, c[0], y, c[1], lv.getBlockState(wp).isAir() ? rock : lv.getBlockState(wp));
                    }
                }
                set(lv, bb, bx, ledgeY, bz, rock);
                for (int y = ledgeY + 1; y <= ledgeY + 2; y++) set(lv, bb, bx, y, bz, Blocks.AIR.defaultBlockState());
            }
            // ---- the nest on the rim above
            int[] np = nestXZ();
            int nxp = np[0], nzp = np[1];
            if (ny != Integer.MIN_VALUE) {
                for (Nest.Part q : Nest.design(nxp * 31L + nzp)) {
                    int x = nxp + q.dx(), y = ny + q.dy(), z = nzp + q.dz();
                    if (!bb.isInside(x, y, z)) continue;
                    BlockPos at = new BlockPos(x, y, z);
                    if (q.state() == null) {                                   // the bed under it: only where the ground is missing
                        if (lv.getBlockState(at).canBeReplaced()) lv.setBlock(at, Blocks.COARSE_DIRT.defaultBlockState(), 2);
                    } else if (Math.abs(q.dx()) > 4 || Math.abs(q.dz()) > 4 || Math.hypot(q.dx(), q.dz()) > 4.2) {
                        // loose feathers on the ground beside it: only on solid ground, never hanging in the air
                        for (int d = 1; d >= -3; d--) {
                            BlockPos f = at.above(d);
                            if (bb.isInside(f) && lv.getBlockState(f).canBeReplaced() && lv.getBlockState(f).getFluidState().isEmpty() && lv.getBlockState(f.below()).isSolidRender()) { lv.setBlock(f, q.state(), 2); break; }
                        }
                    } else lv.setBlock(at, q.state(), 2);
                }
            } else if (bb.isInside(nxp, bb.minY(), nzp)) {                   // a site planned by an older version: the old nest
                int oy = lv.getHeight(Heightmap.Types.WORLD_SURFACE_WG, nxp, nzp);
                for (int x = nxp - 2; x <= nxp + 2; x++) for (int z = nzp - 2; z <= nzp + 2; z++) {
                    set(lv, bb, x, oy - 1, z, Blocks.COARSE_DIRT.defaultBlockState());
                    boolean ring = Math.abs(x - nxp) == 2 || Math.abs(z - nzp) == 2;
                    set(lv, bb, x, oy, z, ring ? Blocks.HAY_BLOCK.defaultBlockState() : Blocks.AIR.defaultBlockState());
                    set(lv, bb, x, oy + 1, z, Blocks.AIR.defaultBlockState());
                }
            }
            // tell the quest about the site once, from the chunk that holds the cave's centre
            if (bb.isInside(lx, y0, lz))
                NEW_SITES.add(new Object[]{lv.getLevel().dimension().identifier().toString(), new BlockPos(nxp, ny != Integer.MIN_VALUE ? ny : -999, nzp), new BlockPos(bx, ledgeY + 1, bz),
                        new BlockPos(lx, y0, lz), new BlockPos(ex, y0, ez), new BlockPos(sx, floor, sz), dnx, dnz});
        }
    }
}
