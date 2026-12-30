package com.combatwalkers.client;

/**
 * Pure layout math for the control-chair pilot HUD.
 *
 * <p>The HUD art is authored for a virtual canvas of at least
 * {@value #DESIGN_WIDTH}x{@value #DESIGN_HEIGHT} GUI pixels. That is the
 * smallest canvas the fixed-size clusters (radar scope, capacitance/heat bars,
 * 182 px shield/armor bars, 108 px hand panels and the fire-control panel)
 * share without colliding. When the real GUI canvas is smaller — a shrunken
 * window or a larger GUI scale — the whole pilot HUD is uniformly scaled down
 * and laid out in a proportionally larger virtual canvas, so every element
 * keeps its relative position and nothing overlaps.
 *
 * <p>Canvases at or above the design size are laid out one-to-one, leaving
 * full-screen layouts untouched.
 */
public final class PilotHudLayout {
    /** Minimum virtual canvas width in GUI pixels. */
    public static final int DESIGN_WIDTH = 640;
    /** Minimum virtual canvas height in GUI pixels. */
    public static final int DESIGN_HEIGHT = 360;

    // Fire-control panel metrics (top-right).
    public static final int FC_MARGIN = 6;
    public static final int FC_PADDING = 5;
    public static final int FC_TITLE_H = 10;
    public static final int FC_ROW_H = 10;
    public static final int FC_MAX_WIDTH = 236;
    /**
     * Vertical clearance above the screen centre band: the panel's bottom
     * edge stays this many GUI pixels above {@code height / 2}, clear of the
     * centre instrument readouts even when the panel and the telemetry share
     * horizontal space on narrow canvases.
     */
    public static final int FC_CENTER_CLEARANCE = 18;

    private PilotHudLayout() {
    }

    /**
     * Uniform scale and virtual canvas for one real GUI canvas.
     *
     * @param scale  {@code <= 1}; multiply virtual coordinates by this to get
     *               real GUI pixels
     * @param width  virtual canvas width, always {@code >= DESIGN_WIDTH}
     * @param height virtual canvas height, always {@code >= DESIGN_HEIGHT}
     */
    public record Viewport(float scale, int width, int height) {
    }

    /**
     * Placement of the fire-control panel for a given virtual canvas.
     *
     * @param shown number of stations that get their two text rows drawn
     * @param more  whether a trailing "+N" row replaces the remaining stations
     * @param rows  text rows below the title ({@code shown * 2 + (more ? 1 : 0)})
     */
    public record FireControlPanel(int x, int top, int width, int shown, boolean more,
                                   int rows, int height) {
        public int bottom() {
            return top + height;
        }
    }

    /**
     * Fits the pilot HUD into the real GUI canvas. The scale is the smaller of
     * the width and height ratios, capped at 1. The virtual canvas is the real
     * canvas divided by that scale (rounded up), so it is never smaller than
     * the design canvas. A canvas of at least {@value #DESIGN_WIDTH}x
     * {@value #DESIGN_HEIGHT} therefore maps one-to-one.
     */
    public static Viewport fit(int guiWidth, int guiHeight) {
        if (guiWidth <= 0 || guiHeight <= 0) {
            return new Viewport(1.0F, Math.max(1, guiWidth), Math.max(1, guiHeight));
        }
        double scale = Math.min(1.0D, Math.min(
                (double) guiWidth / (double) DESIGN_WIDTH,
                (double) guiHeight / (double) DESIGN_HEIGHT));
        // Subtract a tiny epsilon so an exact design-size edge (for example
        // 427 / (427 / 640)) does not round up to 641 from floating error.
        int width = Math.max(DESIGN_WIDTH,
                (int) Math.ceil((double) guiWidth / scale - 1.0E-6D));
        int height = Math.max(DESIGN_HEIGHT,
                (int) Math.ceil((double) guiHeight / scale - 1.0E-6D));
        return new Viewport((float) scale, width, height);
    }

    /**
     * Computes the fire-control panel geometry and how many station entries
     * fit. The row budget is bounded both by the screen bottom and by the
     * centre instrument band: the panel never extends past
     * {@code guiHeight / 2 - FC_CENTER_CLEARANCE}, so additional stations
     * collapse into the existing "+N" row instead of covering the centre
     * readouts or the bottom hand/follower panels.
     *
     * @param guiWidth  virtual canvas width
     * @param guiHeight virtual canvas height
     * @param stations  number of fire-control stations in the snapshot
     */
    public static FireControlPanel fireControlPanel(int guiWidth, int guiHeight, int stations) {
        int width = Math.max(120, Math.min(FC_MAX_WIDTH, guiWidth / 2 - 8));
        int x = guiWidth - FC_MARGIN - width;
        int top = FC_MARGIN;
        int maxBottom = guiHeight / 2 - FC_CENTER_CLEARANCE;
        int rowsBudget = Math.max(3,
                (maxBottom - top - 2 * FC_PADDING - FC_TITLE_H) / FC_ROW_H);
        int total = Math.max(0, stations);
        boolean more = total * 2 > rowsBudget;
        int shown = more ? Math.max(1, (rowsBudget - 1) / 2) : total;
        int rows = shown * 2 + (more ? 1 : 0);
        int height = 2 * FC_PADDING + FC_TITLE_H + rows * FC_ROW_H;
        return new FireControlPanel(x, top, width, shown, more, rows, height);
    }
}
