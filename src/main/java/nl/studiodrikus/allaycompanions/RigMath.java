package nl.studiodrikus.allaycompanions;

/**
 * The coloured allay's body, piece by piece. Geometry and base animation are the vanilla 26.3 AllayModel
 * (createBodyLayer + setupAnim, read from the game itself) and the LivingEntityRenderer pose; on top of that our
 * own liveliness: the wings spread in a V and bend as they flap, the cloak flutters, the body sways.
 * Every piece is one item_display; this gives each its transformation (row-major 4x4, blocks), relative to
 * where that display really is.
 */
public final class RigMath {
    /** display pieces, in this order; "eyes" sits on the head (its own display so shaders can make it glow) */
    public static final String[] PARTS = {"head", "body", "cloak", "right_arm", "left_arm",
        "right_wing", "right_wing1", "right_wing2", "left_wing", "left_wing1", "left_wing2", "eyes"};
    static final int HEAD = 0, BODY = 1, CLOAK = 2, RARM = 3, LARM = 4, RW = 5, LW = 8, EYES = 11;
    private static final float DEG = 0.017453292f;
    public static final double MID = 0.3;   // blocks above the feet: what it turns around in tricks

    /** what AllayRenderState carries, plus our extras */
    public static final class State {
        public float yaw, walkSpeed, walkPos, age, hold, headX, headY, spin;
        /** 0..1 while it swings its arm like a player (hitting, putting something in a chest, placing a torch) */
        public float attack;
        public boolean dancing, spinning;
        /** world rotation (3x3 row-major) about the allay's middle: leaning, tricks; null = upright */
        public double[] orient;
    }

    static double[] id() { return new double[]{1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1}; }
    static double[] mul(double[] a, double[] b) {
        double[] r = new double[16];
        for (int i = 0; i < 4; i++) for (int j = 0; j < 4; j++) {
            double s = 0; for (int k = 0; k < 4; k++) s += a[i*4+k] * b[k*4+j]; r[i*4+j] = s;
        }
        return r;
    }
    static double[] t(double x, double y, double z) { double[] m = id(); m[3] = x; m[7] = y; m[11] = z; return m; }
    static double[] s(double x, double y, double z) { double[] m = id(); m[0] = x; m[5] = y; m[10] = z; return m; }
    static double[] rx(double a) { double c = Math.cos(a), s = Math.sin(a); double[] m = id(); m[5] = c; m[6] = -s; m[9] = s; m[10] = c; return m; }
    static double[] ry(double a) { double c = Math.cos(a), s = Math.sin(a); double[] m = id(); m[0] = c; m[2] = s; m[8] = -s; m[10] = c; return m; }
    static double[] rz(double a) { double c = Math.cos(a), s = Math.sin(a); double[] m = id(); m[0] = c; m[1] = -s; m[4] = s; m[5] = c; return m; }
    /** ModelPart.translateAndRotate (pixels; the 1/16 is in the base): translate, then rotationZYX */
    static double[] part(double x, double y, double z, double xr, double yr, double zr) {
        return mul(mul(mul(t(x, y, z), rz(zr)), ry(yr)), rx(xr));
    }
    static double r(double deg) { return Math.toRadians(deg); }

    /** world point of a spot on a piece (pixels in that piece's own frame), relative to the allay's feet */
    public static double[] point(double[] pieceMatrix, double px, double py, double pz) {
        // undo the item frame (16,-16,-16) -> piece pixels
        double[] m = mul(pieceMatrix, s(1 / 16.0, -1 / 16.0, -1 / 16.0));
        return new double[]{m[0]*px + m[1]*py + m[2]*pz + m[3], m[4]*px + m[5]*py + m[6]*pz + m[7], m[8]*px + m[9]*py + m[10]*pz + m[11]};
    }

    /** @param ox,oy,oz where the displays really are relative to the allay's feet (they ride it) */
    public static double[][] bones(State st, double ox, double oy, double oz) {
        float ws = st.walkSpeed, wp = st.walkPos, age = st.age, hold = st.hold;
        float f4 = age * 20.0f * DEG + wp;
        float f6 = age * 9.0f * DEG;
        float f7 = Math.min(ws / 0.3f, 1.0f);
        float f8 = 1.0f - f7;
        double rootX = 0, rootY = 0, rootZ = 0, headX = 0, headY = 0, headZ = 0;
        if (st.dancing) {
            float g = age * 8.0f * DEG + ws;
            float f11 = (float) Math.cos(g) * 16.0f * DEG, f12 = st.spin;
            float f13 = (float) Math.cos(g) * 14.0f * DEG, f14 = (float) Math.cos(g) * 30.0f * DEG;
            if (st.spinning) rootY = 12.566371f * f12;
            rootZ = f11 * (1 - f12);
            headY = f14 * (1 - f12);
            headZ = f13 * (1 - f12);
        } else {
            headX = st.headX * DEG;
            headY = st.headY * DEG;
        }
        // Jan's cute pose: wings spread wide in a V, flapping up and down
        double flap = Math.cos(f4) * r(14);
        double wingX = r(35) * (1 - f7) + r(10) * f7 + flap;
        double rWingY = -r(80) + ws * 0.3, lWingY = r(80) - ws * 0.3;
        double bodyX = f7 * 0.7853982f;
        double armX = hold * (-1.0471976f + f7 * (-1.134464f + 1.0471976f));
        double bob = (float) Math.cos(f6) * 0.25f * f8;
        float f11 = f8 * (1 - hold);
        double f12 = 0.43633232f - (float) Math.cos(f6 + 4.712389f) * (float) Math.PI * 0.075f * f11;
        double rArmX = armX, lArmX = armX, cloakX = 0, cloakZ = 0, rArmY = 0.27925268f * hold, lArmY = -0.27925268f * hold, rArmZ = f12, lArmZ = -f12, bodyY = 0;
        // liveliness
        double calm = f8 * (1 - hold);   // holding a bow/sword/item: the body stays put so it sits right in its hand
        rootX += r(5) * Math.sin(age * 0.09) * calm;
        rootZ += r(6) * Math.sin(age * 0.12) * calm;
        headZ += r(9) * Math.sin(age * 0.12 - 0.9) * f8;
        headX += r(4) * Math.sin(age * 0.17 + 0.5);
        cloakX = r(10) * Math.sin(age * 0.35) * (0.6 + 0.8 * f7) + r(18) * f7;
        cloakZ = r(6) * Math.sin(age * 0.23);
        rArmX += r(14) * Math.sin(age * 0.21) * (1 - hold);
        lArmX += r(14) * Math.sin(age * 0.21 + 1.9) * (1 - hold);
        float atk = st.attack;
        if (atk > 0) {                                 // HumanoidModel.setupAttackAnimation, on the allay
            double by = Math.sin(Math.sqrt(atk) * 2 * Math.PI) * 0.2;
            bodyY += by; rArmY += by; lArmY += by; lArmX += by;
            double f = 1 - atk; f *= f; f *= f; f = 1 - f;
            double f1 = Math.sin(f * Math.PI), f2 = Math.sin(atk * Math.PI) * 0.7 * 0.75;
            rArmX -= f1 * 1.2 + f2;
            rArmY += by * 2;
            rArmZ += Math.sin(atk * Math.PI) * -0.4;
        }

        double[] base = t(-ox, -oy, -oz);
        if (st.orient != null) {
            double[] o = st.orient, m = id();
            for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) m[i*4+j] = o[i*3+j];
            base = mul(mul(mul(base, t(0, MID, 0)), m), t(0, -MID, 0));
        }
        base = mul(mul(mul(mul(base, ry(Math.toRadians(180 - st.yaw))), s(-1, -1, 1)), t(0, -1.501, 0)), s(1 / 16.0, 1 / 16.0, 1 / 16.0));
        double[] root = mul(base, part(0, 23.5 + bob, 0, rootX, rootY, rootZ));
        double[] body = mul(root, part(0, -4, 0, bodyX, bodyY, 0));
        double[] head = mul(root, part(0, -3.99, 0, headX, headY, headZ));
        double[][] m = new double[PARTS.length][];
        m[HEAD] = head;
        m[BODY] = body;
        m[CLOAK] = mul(body, part(0, 0, 0, cloakX, 0, cloakZ));
        m[RARM] = mul(body, part(-1.75, 0.5, 0, rArmX, rArmY, rArmZ));
        m[LARM] = mul(body, part(1.75, 0.5, 0, lArmX, lArmY, lArmZ));
        for (int side = 0; side < 2; side++) {
            int sg = side == 0 ? -1 : 1, at = side == 0 ? RW : LW;
            double[] w = mul(body, part(side == 0 ? -0.5 : 0.5, 0, 0.6, wingX, side == 0 ? rWingY : lWingY, 0));
            m[at] = w;
            for (int k = 1; k <= 2; k++) {   // bend only around the joint's own edge: the pieces stay connected
                double bend = sg * (r(9) * Math.sin(f4 - 0.8 * k) + r(5) * k * f7 + r(2) * Math.sin(age * 0.8 + k * 2.3 + sg));
                w = mul(w, part(0, 0, 3, 0, bend, 0));
                m[at + k] = w;
            }
        }
        m[EYES] = head;
        double[] fix = s(16, -16, -16); // item-model frame flip * 16 * undo ItemDisplayRenderer's Y-pi
        for (int i = 0; i < m.length; i++) m[i] = mul(m[i], fix);
        return m;
    }

    /** "[a,b,...]" row-major for the transformation NBT. */
    public static String nbt(double[] m) {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < 16; i++) { if (i > 0) b.append(','); b.append(String.format(java.util.Locale.ROOT, "%.5ff", m[i])); }
        return b.append(']').toString();
    }

}
