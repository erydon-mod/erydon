package com.oliver.erydon.block;

import java.util.ArrayList;
import java.util.List;

/** The same cross sections drive the placed mesh and the owning cell's interaction shape. */
public final class EktabronProfile {
    public static final double LIP_HEIGHT = 2.0 / 16;
    public static final double BODY_SETBACK = 1.0 / 16;
    public static final double GROOVE_DEPTH = 1.0 / 32;
    // Six circular-arc facets inside a scoop, with narrow uncut lands either side.
    private static final double[] SCOOP_PHASES = {0, .1, .15358983848622454, .3, .5, .7, .8464101615137755, .9};

    public record Point(double x, double z) { }
    public record Contour(List<Point> outer, List<Point> body) { }
    private static final Contour[] CONTOURS = makeContours();

    private EktabronProfile() { }

    private static Contour[] makeContours() {
        Contour[] contours = new Contour[EktabronLayout.MAX_DIAMETER + 1];
        for (int d = EktabronLayout.MIN_DIAMETER; d < contours.length; d++) contours[d] = build(d);
        return contours;
    }

    public static Contour contour(int diameter) {
        return CONTOURS[diameter];
    }

    private static Contour build(int diameter) {
        int grooves = Math.max(12, (int) Math.round(Math.PI * diameter) * 4);
        double radius = diameter / 2.0;
        List<Point> outer = new ArrayList<>(grooves * SCOOP_PHASES.length);
        List<Point> body = new ArrayList<>(grooves * SCOOP_PHASES.length);
        for (int groove = 0; groove < grooves; groove++) for (double phase : SCOOP_PHASES) {
            // Cardinal axes land in scoop centres. The half-pitch offset also
            // retains real body lands inside D6's very small diagonal cells.
            double angle = Math.PI * 2 * (groove + phase - .5) / grooves;
            double scoop = 0;
            if (phase >= .1 && phase <= .9) {
                double t = (phase - .5) / .4;
                scoop = GROOVE_DEPTH * Math.sqrt(Math.max(0, 1 - t * t));
            }
            outer.add(new Point(.5 + radius * Math.cos(angle), .5 + radius * Math.sin(angle)));
            double bodyRadius = radius - BODY_SETBACK - scoop;
            body.add(new Point(.5 + bodyRadius * Math.cos(angle), .5 + bodyRadius * Math.sin(angle)));
        }
        return new Contour(List.copyOf(outer), List.copyOf(body));
    }
}
