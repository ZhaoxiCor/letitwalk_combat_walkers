package com.combatwalkers.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PilotHudLayoutTest {
    private static final float EPS = 1.0E-4F;

    @Test
    void designCanvasAndLargerAreLaidOutOneToOne() {
        for (int[] size : new int[][]{{640, 360}, {1280, 720}, {800, 600}, {1920, 1080}, {2560, 1440}}) {
            PilotHudLayout.Viewport view = PilotHudLayout.fit(size[0], size[1]);
            assertEquals(1.0F, view.scale(), 0.0F, "scale at " + size[0] + "x" + size[1]);
            assertEquals(size[0], view.width(), "width at " + size[0] + "x" + size[1]);
            assertEquals(size[1], view.height(), "height at " + size[0] + "x" + size[1]);
        }
    }

    @Test
    void smallerCanvasShrinksUniformlyOntoTheDesignMinimum() {
        PilotHudLayout.Viewport hd = PilotHudLayout.fit(480, 270);
        assertEquals(0.75F, hd.scale(), EPS);
        assertEquals(640, hd.width());
        assertEquals(360, hd.height());

        PilotHudLayout.Viewport qhd = PilotHudLayout.fit(512, 288);
        assertEquals(0.8F, qhd.scale(), EPS);
        assertEquals(640, qhd.width());
        assertEquals(360, qhd.height());
    }

    @Test
    void heightLimitedCanvasKeepsMinimumHeightAndWidensVirtually() {
        PilotHudLayout.Viewport view = PilotHudLayout.fit(480, 240);
        assertEquals(240.0F / 360.0F, view.scale(), EPS);
        assertEquals(720, view.width());
        assertEquals(360, view.height());

        PilotHudLayout.Viewport wide = PilotHudLayout.fit(1024, 300);
        assertEquals(300.0F / 360.0F, wide.scale(), EPS);
        assertEquals(1229, wide.width());
        assertEquals(360, wide.height());
    }

    @Test
    void widthLimitedCanvasKeepsMinimumWidthAndHeightsVirtually() {
        PilotHudLayout.Viewport view = PilotHudLayout.fit(320, 240);
        assertEquals(0.5F, view.scale(), EPS);
        assertEquals(640, view.width());
        assertEquals(480, view.height());

        PilotHudLayout.Viewport taller = PilotHudLayout.fit(600, 400);
        assertEquals(600.0F / 640.0F, taller.scale(), EPS);
        assertEquals(640, taller.width());
        assertEquals(427, taller.height());
    }

    @Test
    void oddWindowSizesRoundTheVirtualCanvasUpNotTheScale() {
        PilotHudLayout.Viewport view = PilotHudLayout.fit(427, 240);
        assertEquals(240.0F / 360.0F, view.scale(), EPS);
        assertEquals(641, view.width());
        assertEquals(360, view.height());

        PilotHudLayout.Viewport justBelowDesign = PilotHudLayout.fit(639, 359);
        assertEquals(359.0F / 360.0F, justBelowDesign.scale(), EPS);
        assertEquals(641, justBelowDesign.width());
        assertEquals(360, justBelowDesign.height());
    }

    @Test
    void anyCanvasFromVanillaMinimumUpwardsMapsToAtLeastTheDesignCanvas() {
        for (int width = 320; width <= 2600; width += 37) {
            for (int height = 240; height <= 1500; height += 31) {
                PilotHudLayout.Viewport view = PilotHudLayout.fit(width, height);
                String where = width + "x" + height;
                assertTrue(view.scale() > 0.0F && view.scale() <= 1.0F, "scale " + where);
                assertTrue(view.width() >= PilotHudLayout.DESIGN_WIDTH, "virtual width " + where);
                assertTrue(view.height() >= PilotHudLayout.DESIGN_HEIGHT, "virtual height " + where);
                // The virtual canvas covers the whole real canvas, never less,
                // and never overshoots it by a full GUI pixel.
                double mappedWidth = view.width() * (double) view.scale();
                double mappedHeight = view.height() * (double) view.scale();
                assertTrue(mappedWidth >= width - 0.01D && mappedWidth < width + 1.01D,
                        "mapped width " + mappedWidth + " for " + where);
                assertTrue(mappedHeight >= height - 0.01D && mappedHeight < height + 1.01D,
                        "mapped height " + mappedHeight + " for " + where);
            }
        }
    }

    @Test
    void fireControlPanelMatchesLegacyGeometryForAFullFiveStationReadout() {
        PilotHudLayout.FireControlPanel panel = PilotHudLayout.fireControlPanel(640, 360, 5);
        assertEquals(398, panel.x());
        assertEquals(6, panel.top());
        assertEquals(236, panel.width());
        assertEquals(5, panel.shown());
        assertFalse(panel.more());
        assertEquals(10, panel.rows());
        assertEquals(120, panel.height());
        assertEquals(126, panel.bottom());
    }

    @Test
    void sixStationsStillFitAtTheDesignCanvasWithoutCollapsing() {
        PilotHudLayout.FireControlPanel panel = PilotHudLayout.fireControlPanel(640, 360, 6);
        assertEquals(6, panel.shown());
        assertFalse(panel.more());
        assertEquals(12, panel.rows());
        assertEquals(140, panel.height());
        assertEquals(146, panel.bottom());
    }

    @Test
    void overloadCollapsesIntoMoreRowAboveTheCentreInstrumentBand() {
        PilotHudLayout.FireControlPanel panel = PilotHudLayout.fireControlPanel(640, 360, 7);
        assertEquals(6, panel.shown());
        assertTrue(panel.more());
        assertEquals(13, panel.rows());
        assertEquals(150, panel.height());
        assertEquals(156, panel.bottom());
        assertTrue(panel.bottom() <= 360 / 2 - PilotHudLayout.FC_CENTER_CLEARANCE);

        PilotHudLayout.FireControlPanel max = PilotHudLayout.fireControlPanel(640, 360, 16);
        assertEquals(6, max.shown());
        assertTrue(max.more());
        assertEquals(13, max.rows());
        assertEquals(156, max.bottom());
        // Still clear of the right-hand panel row and its follower list.
        assertTrue(max.bottom() <= 360 - 30 - 26);
    }

    @Test
    void tallerCanvasShowsMoreStationsBeforeCollapsing() {
        PilotHudLayout.FireControlPanel hd = PilotHudLayout.fireControlPanel(1280, 720, 16);
        assertEquals(15, hd.shown());
        assertTrue(hd.more());
        assertTrue(hd.bottom() <= 720 / 2 - PilotHudLayout.FC_CENTER_CLEARANCE);

        PilotHudLayout.FireControlPanel tall = PilotHudLayout.fireControlPanel(1920, 1080, 16);
        assertEquals(16, tall.shown());
        assertFalse(tall.more());
        assertEquals(32, tall.rows());
        assertTrue(tall.bottom() <= 1080 / 2 - PilotHudLayout.FC_CENTER_CLEARANCE);
    }

    @Test
    void fireControlPanelNeverCrossesTheCentreBandOrRightEdgeForAnyVirtualCanvas() {
        int[] widths = {640, 641, 720, 960, 1280, 1920, 2560};
        int[] heights = {360, 361, 400, 480, 600, 720, 1080, 1440};
        for (int width : widths) {
            for (int height : heights) {
                for (int stations = 1; stations <= 16; stations++) {
                    PilotHudLayout.FireControlPanel panel =
                            PilotHudLayout.fireControlPanel(width, height, stations);
                    String where = width + "x" + height + " stations=" + stations;
                    assertTrue(panel.shown() >= 1, "shown " + where);
                    assertTrue(panel.shown() <= stations, "shown<=stations " + where);
                    if (panel.more()) {
                        assertTrue(panel.shown() < stations, "more hides something " + where);
                    } else {
                        assertEquals(stations, panel.shown(), "all shown " + where);
                    }
                    assertEquals(panel.shown() * 2 + (panel.more() ? 1 : 0), panel.rows(), "rows " + where);
                    assertEquals(2 * PilotHudLayout.FC_PADDING + PilotHudLayout.FC_TITLE_H
                            + panel.rows() * PilotHudLayout.FC_ROW_H, panel.height(), "height " + where);
                    assertTrue(panel.bottom() <= height / 2 - PilotHudLayout.FC_CENTER_CLEARANCE,
                            "centre clearance " + where + " bottom=" + panel.bottom());
                    assertTrue(panel.bottom() <= height - 30 - 26,
                            "hand panel clearance " + where + " bottom=" + panel.bottom());
                    assertTrue(panel.x() >= 0 && panel.x() + panel.width() <= width - PilotHudLayout.FC_MARGIN,
                            "right edge " + where);
                    assertTrue(panel.width() >= 120 && panel.width() <= PilotHudLayout.FC_MAX_WIDTH,
                            "panel width " + where);
                }
            }
        }
    }
}
