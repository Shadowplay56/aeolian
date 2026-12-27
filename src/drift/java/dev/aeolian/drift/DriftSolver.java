package dev.aeolian.drift;

import java.util.random.RandomGenerator;

/**
 * Werner's (1995) dune automaton. Loose blocks hop downwind, land in the wind shadow of higher ground or by chance,
 * and slide when a step gets too steep.
 *
 * <p>Each row along the wind is a loop: a block that would leave the dune field re-enters at the upwind end of its row
 * and keeps hopping. Only blocks wrap; heights and wind shadow never do.
 */
public final class DriftSolver {
    /** Tangent of 15 degrees. */
    private static final double SHADOW_SLOPE = 0.268;

    /**
     * What is blown about. Heights are in whatever unit the field uses.
     *
     * @param hop columns per hop. Rows end at a gap wider than this; smaller patches of grass or water are blown across
     * @param maxRise the highest step it is blown up
     * @param maxStep steeper steps slide
     * @param byDepth it slides because it lies deeper than next door, not because the ground is steep, and only ever downhill.
     *        So a steep slope holds an even cover, however thick
     * @param shelter only what is at least this much higher shelters the ground behind it
     * @param shadowReach columns the wind shadow can reach
     * @param shadowSlope how much the wind shadow sinks per column
     * @param dropOnLoose the chance to come to rest on the same material, and
     * @param dropOnBare on bare ground
     */
    public record Material(int hop, int maxRise, int maxStep, boolean byDepth, int shelter, int shadowReach, double shadowSlope, double dropOnLoose, double dropOnBare) {
        /** In whole blocks. */
        public static final Material SAND = new Material(5, 2, 1, false, 1, 48, SHADOW_SLOPE, 0.6, 0.4);
        /** In layers, eight to a block. Leaves fly further than sand, over houses too, and lie flatter. Single steps don't shelter them, or hilly ground would hold them all and none would reach a wall. */
        public static final Material LEAVES = new Material(8, 32, 3, false, 9, 24, 8 * SHADOW_SLOPE, 0.3, 0.15);
        /** In layers. Snow flies over houses too, but every step in the ground catches some. */
        public static final Material SNOW = new Material(6, 40, 4, true, 3, 32, 8 * SHADOW_SLOPE, 0.4, 0.2);
    }

    /** Far more hops than any block needs; only guards against an endless loop. */
    private static final int MAX_HOPS = 400;
    private static final int[] SIDE_X = {1, 0, -1, 0};
    private static final int[] SIDE_Z = {0, 1, 0, -1};

    private final DriftField field;
    private final RandomGenerator random;
    private final double windX;
    private final double windZ;
    private final Material material;
    /** Where the block in the air is. */
    private double x;
    private double z;

    /** @param windX and windZ are the direction the wind blows to, with length 1 */
    public DriftSolver(DriftField field, RandomGenerator random, double windX, double windZ) {
        this(field, random, windX, windZ, Material.SAND);
    }

    public DriftSolver(DriftField field, RandomGenerator random, double windX, double windZ, Material material) {
        this.field = field;
        this.random = random;
        this.windX = windX;
        this.windZ = windZ;
        this.material = material;
    }

    /** Gives the wind one chance to move the top block of this column. Returns whether anything moved. */
    public boolean poll(int fromX, int fromZ) {
        if (!field.isLoose(fromX, fromZ) || field.ground(fromX, fromZ) == DriftField.Ground.PLANT || inShadow(fromX, fromZ)) return false;
        field.lift(fromX, fromZ);
        x = fromX;
        z = fromZ;
        if (!fly() || !settle(cellX(), cellZ())) {
            field.drop(fromX, fromZ);
            return false;
        }
        fill(fromX, fromZ);
        return true;
    }

    /** Moves one loose block by hand, for example with a shovel. The ground around both places slides as usual. */
    public boolean shovel(int fromX, int fromZ, int toX, int toZ) {
        if (!field.isLoose(fromX, fromZ)) return false;
        field.lift(fromX, fromZ);
        if (!settle(toX, toZ)) {
            field.drop(fromX, fromZ);
            return false;
        }
        fill(fromX, fromZ);
        return true;
    }

    /** Adds one new block here, or lets it slide down the sides. Returns false if there is no place for it. */
    public boolean add(int toX, int toZ) {
        return canLand(field.ground(toX, toZ)) && settle(toX, toZ);
    }

    /** Hops until the block comes down. Returns false if there is nowhere to go. */
    private boolean fly() {
        for (int hop = 0; hop < MAX_HOPS; hop++) {
            if (!hop() && !reenter()) return false;
            int cx = cellX();
            int cz = cellZ();
            if (field.ground(cx, cz) == DriftField.Ground.PLANT || inShadow(cx, cz)
                    || random.nextDouble() < (field.isLoose(cx, cz) ? material.dropOnLoose : material.dropOnBare)) {
                return true;
            }
        }
        return false;
    }

    /** One hop downwind, stopping at the foot of a wall. Returns false if the row ends here. */
    private boolean hop() {
        int height = field.surface(cellX(), cellZ());
        for (int step = 1; step <= 2 * material.hop; step++) {
            if (step > material.hop && canLand(field.ground(cellX(), cellZ()))) return true;
            int nextX = cell(x + windX);
            int nextZ = cell(z + windZ);
            int next = field.surface(nextX, nextZ);
            if (next == DriftField.UNKNOWN) return false;
            if (next - height > material.maxRise && canLand(field.ground(cellX(), cellZ()))) return true;
            height = next;
            x += windX;
            z += windZ;
        }
        return canLand(field.ground(cellX(), cellZ()));
    }

    /** Goes upwind along the row to where the dune field begins. Returns false if this row has no dune field. */
    private boolean reenter() {
        double entryX = 0;
        double entryZ = 0;
        boolean found = false;
        for (int gap = 0; !found || gap <= material.hop; ) {
            DriftField.Ground ground = field.ground(cellX(), cellZ());
            if (ground == DriftField.Ground.UNLOADED) break;
            if (canLand(ground)) {
                entryX = x;
                entryZ = z;
                found = true;
                gap = 0;
            } else {
                gap++;
            }
            x -= windX;
            z -= windZ;
        }
        x = entryX;
        z = entryZ;
        return found;
    }

    private static boolean canLand(DriftField.Ground ground) {
        return ground == DriftField.Ground.OPEN || ground == DriftField.Ground.PLANT;
    }

    private boolean inShadow(int cx, int cz) {
        int height = field.surface(cx, cz);
        for (int k = 1; k <= material.shadowReach; k++) {
            int upwind = field.surface(cell(cx - k * windX), cell(cz - k * windZ));
            if (upwind == DriftField.UNKNOWN) return false;
            if (upwind - height >= Math.max(material.shelter, material.shadowSlope * k)) return true;
        }
        return false;
    }

    /** Drops the lifted block here, or lets it slide down the steepest side first. */
    private boolean settle(int cx, int cz) {
        while (true) {
            int steepest = -1;
            int drop = material.maxStep;
            int first = random.nextInt(4);
            for (int i = 0; i < 4; i++) {
                int side = (first + i) & 3;
                DriftField.Ground ground = field.ground(cx + SIDE_X[side], cz + SIDE_Z[side]);
                if (ground == DriftField.Ground.UNLOADED || ground == DriftField.Ground.CLOSED) continue;
                int down = step(cx, cz, 1, cx + SIDE_X[side], cz + SIDE_Z[side]);
                if (down > drop) {
                    drop = down;
                    steepest = side;
                }
            }
            if (steepest < 0) return field.drop(cx, cz);
            cx += SIDE_X[steepest];
            cz += SIDE_Z[steepest];
        }
    }

    /** Lets loose neighbours slide into a column that just got lower. */
    private void fill(int cx, int cz) {
        while (true) {
            int steepest = -1;
            int rise = material.maxStep;
            int first = random.nextInt(4);
            for (int i = 0; i < 4; i++) {
                int side = (first + i) & 3;
                int nx = cx + SIDE_X[side];
                int nz = cz + SIDE_Z[side];
                if (!field.isLoose(nx, nz)) continue;
                int up = step(nx, nz, 0, cx, cz);
                if (up > rise) {
                    rise = up;
                    steepest = side;
                }
            }
            if (steepest < 0) return;
            int nx = cx + SIDE_X[steepest];
            int nz = cz + SIDE_Z[steepest];
            field.lift(nx, nz);
            if (!field.drop(cx, cz)) {
                field.drop(nx, nz);
                return;
            }
            cx = nx;
            cz = nz;
        }
    }

    /** How far the material here stands above that next door. */
    private int step(int hx, int hz, int added, int lx, int lz) {
        int down = field.surface(hx, hz) - field.surface(lx, lz);
        if (!material.byDepth) return down + added;
        return down > 0 ? field.depth(hx, hz) + added - field.depth(lx, lz) : 0;
    }

    private int cellX() {
        return cell(x);
    }

    private int cellZ() {
        return cell(z);
    }

    private static int cell(double position) {
        return (int) Math.floor(position + 0.5);
    }
}
