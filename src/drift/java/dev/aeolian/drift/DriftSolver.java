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
    private static final int HOP = 5;
    /** Rows end at a gap wider than one hop. Smaller patches of grass or water are blown across. */
    private static final int MAX_GAP = HOP;
    private static final int MAX_RISE = 2;
    private static final int MAX_STEP = 1;
    private static final int SHADOW_REACH = 48;
    /** Tangent of 15 degrees. */
    private static final double SHADOW_SLOPE = 0.268;
    private static final double DROP_ON_LOOSE = 0.6;
    private static final double DROP_ON_BARE = 0.4;
    /** Far more hops than any block needs; only guards against an endless loop. */
    private static final int MAX_HOPS = 400;
    private static final int[] SIDE_X = {1, 0, -1, 0};
    private static final int[] SIDE_Z = {0, 1, 0, -1};

    private final DriftField field;
    private final RandomGenerator random;
    private final double windX;
    private final double windZ;
    /** Where the block in the air is. */
    private double x;
    private double z;

    /** @param windX and windZ are the direction the wind blows to, with length 1 */
    public DriftSolver(DriftField field, RandomGenerator random, double windX, double windZ) {
        this.field = field;
        this.random = random;
        this.windX = windX;
        this.windZ = windZ;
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

    /** Hops until the block comes down. Returns false if there is nowhere to go. */
    private boolean fly() {
        for (int hop = 0; hop < MAX_HOPS; hop++) {
            if (!hop() && !reenter()) return false;
            int cx = cellX();
            int cz = cellZ();
            if (field.ground(cx, cz) == DriftField.Ground.PLANT || inShadow(cx, cz)
                    || random.nextDouble() < (field.isLoose(cx, cz) ? DROP_ON_LOOSE : DROP_ON_BARE)) {
                return true;
            }
        }
        return false;
    }

    /** One hop downwind, stopping at the foot of a wall. Returns false if the row ends here. */
    private boolean hop() {
        int height = field.surface(cellX(), cellZ());
        for (int step = 1; step <= HOP + MAX_GAP; step++) {
            if (step > HOP && canLand(field.ground(cellX(), cellZ()))) return true;
            int nextX = cell(x + windX);
            int nextZ = cell(z + windZ);
            int next = field.surface(nextX, nextZ);
            if (next == DriftField.UNKNOWN) return false;
            if (next - height > MAX_RISE && canLand(field.ground(cellX(), cellZ()))) return true;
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
        for (int gap = 0; !found || gap <= MAX_GAP; ) {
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
        for (int k = 1; k <= SHADOW_REACH; k++) {
            int upwind = field.surface(cell(cx - k * windX), cell(cz - k * windZ));
            if (upwind == DriftField.UNKNOWN) return false;
            if (upwind - height >= Math.max(MAX_STEP, SHADOW_SLOPE * k)) return true;
        }
        return false;
    }

    /** Drops the lifted block here, or lets it slide down the steepest side first. */
    private boolean settle(int cx, int cz) {
        while (true) {
            int height = field.surface(cx, cz) + 1;
            int steepest = -1;
            int drop = MAX_STEP;
            int first = random.nextInt(4);
            for (int i = 0; i < 4; i++) {
                int side = (first + i) & 3;
                DriftField.Ground ground = field.ground(cx + SIDE_X[side], cz + SIDE_Z[side]);
                if (ground == DriftField.Ground.UNLOADED || ground == DriftField.Ground.CLOSED) continue;
                int down = height - field.surface(cx + SIDE_X[side], cz + SIDE_Z[side]);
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
            int height = field.surface(cx, cz);
            int steepest = -1;
            int rise = MAX_STEP;
            int first = random.nextInt(4);
            for (int i = 0; i < 4; i++) {
                int side = (first + i) & 3;
                int nx = cx + SIDE_X[side];
                int nz = cz + SIDE_Z[side];
                if (!field.isLoose(nx, nz)) continue;
                int up = field.surface(nx, nz) - height;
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
