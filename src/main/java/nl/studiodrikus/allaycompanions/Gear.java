package nl.studiodrikus.allaycompanions;

/**
 * The coloured allay's shoulder bag and lantern, with a little physics so they move like real things.
 * The bag hangs on a strap looped around the body: over one shoulder (between head and arm), across chest and back,
 * its two ends holding the bag at the other hip. What it feels is gravity minus the body's own acceleration, so it
 * swings out when the allay turns and stays pressed to its side in a looping; the strap keeps it between arm and
 * waist, and the strap always runs from the shoulder to the bag's rings. Its lid lifts a little when it's jolted.
 * The lantern hangs from its handle in the left hand (from the belt while that hand holds something), swings, twists
 * a bit when the allay turns, and settles.
 * Everything here is in blocks relative to the pieces' riding point; out: row-major display transformations.
 */
final class Gear {
    static final double[] S0 = {1.1, 0.12, 0.0};     // shoulder (body pixels: y down, front -z): on top of the body, under the head
    static final double[] R0 = {-2.1, 1.8, 0.0};     // the bag at rest: on the other side, under the arm, at the waist
    static final double[] HINGE = {0, -0.2064 / 16, -0.5616 / 16};  // the lid's hinge in the bag model
    static final double RING = 1.097;                                // its two loops, on its top corners: this far either side of the middle (pixels)
    static final double HANDLE = 0.3744 / 16;

    static final class Out { double[][] straps = new double[ColourRig.STRAPS][]; double[] bag, flap, handle, lantern; }

    // state
    double[] bd, bv = new double[3], bu, buv = new double[3]; double slide, sv;
    double[] ld, lv2 = new double[3], ld2, lv3 = new double[3];
    double flapA, flapV; double[] flapPrev;
    double spin, spinV, prevYaw = Double.NaN;
    double[][] hist = new double[3][]; int nh;

    void reset() { bd = null; bu = null; ld = null; ld2 = null; nh = 0; flapPrev = null; slide = sv = 0; bv = new double[3]; lv2 = new double[3]; lv3 = new double[3]; }

    /** the allay's hitbox (0.35 x 0.6), a little roomier: bag and lantern never swing outside it (blocks, from its feet) */
    static final double BOX = 0.175 + 0.15, BOX_LO = -0.08, BOX_HI = 0.65;
    double feetY;   // where its feet are, relative to the pieces' riding point
    double[] inBox(double[] p) {
        return new double[]{clamp(p[0], -BOX, BOX), clamp(p[1], BOX_LO + feetY, BOX_HI + feetY), clamp(p[2], -BOX, BOX)};
    }

    Out step(double[] body, double[] larm, double[] origin, boolean busy, double feetOffsetY) {
        feetY = feetOffsetY;
        double[] mb = RigMath.mul(body, RigMath.s(1 / 16.0, -1 / 16.0, -1 / 16.0));      // body pixels -> blocks
        double[] ma = RigMath.mul(larm, RigMath.s(1 / 16.0, -1 / 16.0, -1 / 16.0));
        double[] bx = {mb[0] * 16, mb[4] * 16, mb[8] * 16}, by = {mb[1] * 16, mb[5] * 16, mb[9] * 16}, bz = {mb[2] * 16, mb[6] * 16, mb[10] * 16};
        // what the bag feels, in body pixels
        double[] restW = add(at(mb, R0), origin);
        hist[0] = hist[1]; hist[1] = hist[2]; hist[2] = restW; nh = Math.min(3, nh + 1);
        double[] acc = nh == 3 ? add(sub(hist[2], scale(hist[1], 2)), hist[0]) : new double[3];
        double[] felt = sub(new double[]{0, -0.08, 0}, acc);
        double[] fl = {dot(felt, bx), dot(felt, by), dot(felt, bz)};                       // body axes are orthonormal
        // the strap slides a little over the shoulder, never off it
        sv = sv * 0.7 + (-fl[0] * 4 - slide) * 0.15;
        slide = clamp(slide + sv, -0.25, 0.35);
        double[] S = {S0[0] + slide, S0[1], S0[2]};
        double[] rest = nrm(sub(R0, S));
        double L = len(sub(R0, S0));
        double[] tgt = cone(nrm(fl), rest, Math.toRadians(24));
        if (bd == null) bd = rest.clone();
        for (int i = 0; i < 3; i++) { bv[i] = bv[i] * 0.76 + (tgt[i] - bd[i]) * 0.16; bd[i] += bv[i]; }
        bd = nrm(bd);
        double[] M = add(S, scale(bd, L));
        if (M[0] > -2.05) { M[0] = -2.05; bd = nrm(sub(M, S)); M = add(S, scale(bd, L)); }   // never inside the body
        double[] Mbox = inBox(at(mb, M));                                               // and never far from the hitbox
        if (len(sub(Mbox, at(mb, M))) > 1e-9) M = inv(mb, Mbox);
        // it hangs upright by gravity (two hooks share the pull), leaning with what it feels, never more than 30 degrees
        double[] gu = cone(nrm(scale(fl, -1)), new double[]{0, -1, 0}, Math.toRadians(30));
        if (bu == null) bu = gu.clone();
        for (int i = 0; i < 3; i++) { buv[i] = buv[i] * 0.78 + (gu[i] - bu[i]) * 0.14; bu[i] += buv[i]; }
        bu = nrm(bu);
        double[] up = bu;
        double[] out = nrm(sub(new double[]{-1, 0, 0}, scale(up, -up[0])));              // its front faces out, sideways
        double[] side = cross(up, out);
        double[] rf = add(M, scale(side, RING)), rb = sub(M, scale(side, RING));
        if (rf[2] > rb[2]) { double[] t = rf; rf = rb; rb = t; }                         // rf: the front hook
        double[] mid = scale(add(S, M), 0.5);
        double[] cf = {clamp(mid[0], -1.4, 1.4), clamp(mid[1] - 0.1, 0.3, 3.2), -1.1};
        double[] cb = {cf[0], cf[1], 1.1};
        double[] sf = {S[0], S[1], -1.1}, sb = {S[0], S[1], 1.1};
        // one strap: over the shoulder, across chest and back, straight into the loops on the bag's corners
        // (the bag is as deep as the body, so its loops sit right at the body's front and back edges)
        double[][][] segs = {{sf, sb}, {sf, cf}, {cf, rf}, {sb, cb}, {cb, rb}};
        Out o = new Out();
        double[] centre = at(mb, new double[]{0, 2, 0});
        for (int i = 0; i < segs.length; i++) {
            double[] a = at(mb, segs[i][0]), b = at(mb, segs[i][1]);
            o.straps[i] = strap(a, b, sub(scale(add(a, b), 0.5), centre));
        }
        // the bag in blocks: its rings at M, up towards the shoulder, its front facing out from the side
        double[] Mw = at(mb, M);
        double[] upW = nrm(dir(mb, up)), outW = nrm(dir(mb, out));
        double[] H = frame(Mw, upW, outW);
        o.bag = flip(H);
        // the lid
        double[] u = upW;
        if (flapPrev == null) flapPrev = u.clone();
        double jolt = len(sub(u, flapPrev)); flapPrev = u.clone();
        flapV = flapV * 0.7 + jolt * 2.2 - flapA * 0.35;
        flapA = clamp(flapA + flapV, 0, Math.toRadians(55));
        if (flapA == 0 && flapV < 0) flapV = -flapV * 0.35;
        o.flap = flip(RigMath.mul(RigMath.mul(H, RigMath.t(HINGE[0], HINGE[1], HINGE[2])), RigMath.rx(-flapA)));

        // lantern: from the hand (or the belt while busy), the handle first, then the lantern from the handle
        double[] hand = busy ? at(mb, new double[]{1.7, 3.2, 0}) : at(ma, new double[]{0, 3.6, 0});
        double[] downW = nrm(scale(by, 1));                                           // body pixel y points down
        double[] fw = nrm(scale(bz, -1));                                             // body front
        double yaw = Math.atan2(fw[0], fw[2]);
        if (Double.isNaN(prevYaw)) prevYaw = yaw;
        double dyaw = ((yaw - prevYaw + Math.PI * 3) % (Math.PI * 2)) - Math.PI; prevYaw = yaw;
        spinV = spinV * 0.9 - dyaw * 0.6 - spin * 0.05;
        spin = clamp(spin + spinV, -Math.PI / 2, Math.PI / 2);
        double[] feltW = sub(new double[]{0, -0.08, 0}, acc);
        double[] t1 = cone(nrm(feltW), downW, Math.toRadians(55));
        if (ld == null) ld = t1.clone();
        for (int i = 0; i < 3; i++) { lv2[i] = lv2[i] * 0.80 + (t1[i] - ld[i]) * 0.22; ld[i] += lv2[i]; }
        ld = nrm(ld);
        hand = inBox(hand);
        double[] hEnd = add(hand, scale(ld, HANDLE));
        double[] t2 = cone(nrm(feltW), downW, Math.toRadians(70));
        if (ld2 == null) ld2 = t2.clone();
        for (int i = 0; i < 3; i++) { lv3[i] = lv3[i] * 0.84 + (t2[i] - ld2[i]) * 0.12; ld2[i] += lv3[i]; }
        ld2 = nrm(ld2);
        // the lantern can't swing into the body: push it out of the body (and cloak), then hang it that way
        double[] lc = inv(mb, add(hEnd, scale(ld2, 0.7 / 16)));
        double[] pushed = outOfBox(lc, -1.5 - 0.7, 1.5 + 0.7, -0.5, 5.2, -1.0 - 0.7, 1.0 + 0.7);
        if (pushed != lc) { lv3 = new double[3]; ld2 = nrm(sub(at(mb, pushed), hEnd)); }
        o.handle = flip(frame(hand, scale(ld, -1), rot(fw, scale(ld, -1), spin)));
        o.lantern = flip(frame(hEnd, scale(ld2, -1), rot(fw, scale(ld2, -1), spin * 1.3)));
        return o;
    }

    // ---- helpers ----
    static double[] at(double[] m, double[] p) { return new double[]{m[0]*p[0] + m[1]*p[1] + m[2]*p[2] + m[3], m[4]*p[0] + m[5]*p[1] + m[6]*p[2] + m[7], m[8]*p[0] + m[9]*p[1] + m[10]*p[2] + m[11]}; }
    /** body pixels of a point (mb is a rotation scaled by 1/16 plus a shift) */
    static double[] inv(double[] m, double[] w) {
        double[] d = {w[0] - m[3], w[1] - m[7], w[2] - m[11]};
        return new double[]{(m[0]*d[0] + m[4]*d[1] + m[8]*d[2]) * 256, (m[1]*d[0] + m[5]*d[1] + m[9]*d[2]) * 256, (m[2]*d[0] + m[6]*d[1] + m[10]*d[2]) * 256};
    }
    static double[] dir(double[] m, double[] p) { return new double[]{m[0]*p[0] + m[1]*p[1] + m[2]*p[2], m[4]*p[0] + m[5]*p[1] + m[6]*p[2], m[8]*p[0] + m[9]*p[1] + m[10]*p[2]}; }
    /** columns x, up, front at a point (unflipped) */
    static double[] frame(double[] at, double[] up, double[] front) {
        double[] u = nrm(up), f = sub(front, scale(u, dot(front, u)));
        if (len(f) < 1e-6) f = Math.abs(u[1]) < 0.9 ? new double[]{0, 1, 0} : new double[]{1, 0, 0};
        f = nrm(sub(f, scale(u, dot(f, u))));
        double[] x = cross(u, f);
        return new double[]{x[0], u[0], f[0], at[0], x[1], u[1], f[1], at[1], x[2], u[2], f[2], at[2], 0, 0, 0, 1};
    }
    /** the item display turns its item a half turn around Y: undo it */
    static double[] flip(double[] m) { return RigMath.mul(m, RigMath.ry(Math.PI)); }
    /** a strap piece (1 block along +y in its model) stretched from a to b, lying flat on the body */
    static double[] strap(double[] a, double[] b, double[] outward) {
        double[] d = sub(b, a); double L = Math.max(len(d), 1e-6); double[] y = scale(d, 1 / L);
        double[] x = cross(y, outward); x = len(x) > 1e-6 ? nrm(x) : nrm(cross(y, new double[]{0.3, 0.1, 1}));
        double[] z = cross(x, y);
        return flip(new double[]{x[0], y[0] * L, z[0], a[0], x[1], y[1] * L, z[1], a[1], x[2], y[2] * L, z[2], a[2], 0, 0, 0, 1});
    }
    static double[] cone(double[] t, double[] axis, double max) {
        double c = clamp(dot(t, axis), -1, 1);
        if (Math.acos(c) <= max) return t;
        double[] side = sub(t, scale(axis, c));
        if (len(side) < 1e-9) return axis.clone();
        side = nrm(side);
        return add(scale(axis, Math.cos(max)), scale(side, Math.sin(max)));
    }
    static double[] rot(double[] v, double[] axis, double a) {
        double[] k = nrm(axis);
        return add(add(scale(v, Math.cos(a)), scale(cross(k, v), Math.sin(a))), scale(k, dot(k, v) * (1 - Math.cos(a))));
    }
    /** a point inside a box is moved to the nearest face (returns the same array when it's outside) */
    static double[] outOfBox(double[] p, double x0, double x1, double y0, double y1, double z0, double z1) {
        if (p[0] <= x0 || p[0] >= x1 || p[1] <= y0 || p[1] >= y1 || p[2] <= z0 || p[2] >= z1) return p;
        double[] q = p.clone();
        double[] d = {p[0] - x0, x1 - p[0], p[1] - y0, y1 - p[1], p[2] - z0, z1 - p[2]};
        int k = 0; for (int i = 1; i < 6; i++) if (d[i] < d[k]) k = i;
        switch (k) { case 0 -> q[0] = x0; case 1 -> q[0] = x1; case 2 -> q[1] = y0; case 3 -> q[1] = y1; case 4 -> q[2] = z0; default -> q[2] = z1; }
        return q;
    }
    static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }
    static double[] add(double[] a, double[] b) { return new double[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]}; }
    static double[] sub(double[] a, double[] b) { return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
    static double[] scale(double[] a, double s) { return new double[]{a[0] * s, a[1] * s, a[2] * s}; }
    static double dot(double[] a, double[] b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
    static double len(double[] a) { return Math.sqrt(dot(a, a)); }
    static double[] nrm(double[] a) { double l = len(a); return l < 1e-12 ? a.clone() : scale(a, 1 / l); }
    static double[] cross(double[] a, double[] b) { return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]}; }
}
