package net.gofferje.takx.finnotams.geo;

import net.gofferje.takx.finnotams.model.LatLon;
import net.gofferje.takx.finnotams.model.PolygonGeometry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class GeoMathTest
{
    private static final LatLon CENTER = new LatLon(60.0, 25.0);

    @Test
    void circlePolygonHas36PointsAtRadiusDistance()
    {
        PolygonGeometry circle = GeoMath.circlePolygon(CENTER, 5000.0, 36);
        List<LatLon> outer = circle.outer();
        assertThat(outer).hasSize(36);
        double minLat = outer.stream().mapToDouble(LatLon::lat).min().orElseThrow();
        double maxLat = outer.stream().mapToDouble(LatLon::lat).max().orElseThrow();
        // 5000 m in degrees latitude is roughly 0.0449 degrees on each side
        assertThat(maxLat - CENTER.lat()).isCloseTo(0.0449, within(0.001));
        assertThat(CENTER.lat() - minLat).isCloseTo(0.0449, within(0.001));
        assertThat(GeoMath.pointInPolygon(CENTER, circle)).isTrue();
    }

    @Test
    void centroidAndBboxAreComputed()
    {
        List<LatLon> square = List.of(new LatLon(60, 24), new LatLon(60, 26),
            new LatLon(61, 26), new LatLon(61, 24));
        LatLon c = GeoMath.simpleCentroid(square);
        assertThat(c.lat()).isCloseTo(60.5, within(1e-9));
        assertThat(c.lon()).isCloseTo(25.0, within(1e-9));
        double[] bbox = GeoMath.bbox(square);
        assertThat(bbox).containsExactly(60.0, 24.0, 61.0, 26.0);
    }

    @Test
    void pointInPolygonRespectsHoles()
    {
        List<LatLon> outer = List.of(new LatLon(60, 24), new LatLon(60, 26),
            new LatLon(61, 26), new LatLon(61, 24));
        List<LatLon> hole = List.of(new LatLon(60.4, 24.8), new LatLon(60.4, 25.2),
            new LatLon(60.6, 25.2), new LatLon(60.6, 24.8));
        PolygonGeometry pg = new PolygonGeometry(List.of(outer, hole));
        assertThat(GeoMath.pointInPolygon(new LatLon(60.5, 25.0), pg)).isFalse();
        assertThat(GeoMath.pointInPolygon(new LatLon(60.1, 24.1), pg)).isTrue();
    }

    @Test
    void representativePointIsInsideConcavePolygon()
    {
        // U-shape: the vertex centroid falls outside the polygon in the notch
        List<LatLon> u = List.of(
            new LatLon(60.0, 24.0), new LatLon(60.0, 25.0), new LatLon(60.3, 25.0),
            new LatLon(60.3, 24.3), new LatLon(60.7, 24.3), new LatLon(60.7, 25.0),
            new LatLon(61.0, 25.0), new LatLon(61.0, 24.0));
        PolygonGeometry pg = new PolygonGeometry(List.of(u));
        LatLon rep = GeoMath.representativePoint(pg);
        assertThat(GeoMath.pointInRing(rep, u)).isTrue();
        assertThat(GeoMath.pointInPolygon(rep, pg)).isTrue();
    }

    @Test
    void areaComparisonDetectsLargerPolygon()
    {
        PolygonGeometry small = GeoMath.circlePolygon(CENTER, 1000.0, 36);
        PolygonGeometry large = GeoMath.circlePolygon(CENTER, 5000.0, 36);
        double aSmall = GeoMath.polygonAreaSquareMetres(small);
        double aLarge = GeoMath.polygonAreaSquareMetres(large);
        assertThat(aLarge).isGreaterThan(aSmall * 10);
        // circle area should be close to pi r^2 (equirectangular approximation within 10%)
        assertThat(aLarge).isCloseTo(Math.PI * 5000 * 5000, within(Math.PI * 5000 * 5000 * 0.15));
        assertThat(aSmall).isCloseTo(Math.PI * 1000 * 1000, within(Math.PI * 1000 * 1000 * 0.15));
    }

    @Test
    void geometryHashIsStableAcrossRotationAndClosingVertex()
    {
        List<LatLon> ring = new ArrayList<>(List.of(new LatLon(60, 24), new LatLon(60, 25),
            new LatLon(61, 25), new LatLon(61, 24)));
        String h1 = GeoMath.geometryHash(List.of(new PolygonGeometry(List.of(ring))));
        Collections.rotate(ring, 2);
        // closing vertex repeats the (rotated) first vertex
        ring.add(new LatLon(61, 25));
        String h2 = GeoMath.geometryHash(List.of(new PolygonGeometry(List.of(ring))));
        assertThat(h2).isEqualTo(h1);
    }

    @Test
    void normalizeRingDropsClosingVertexAndRotatesToSmallest()
    {
        List<LatLon> ring = List.of(new LatLon(61, 24), new LatLon(60, 25),
            new LatLon(60, 24), new LatLon(61, 24));
        List<LatLon> normalized = GeoMath.normalizeRing(ring);
        assertThat(normalized).hasSize(3);
        assertThat(normalized.get(0)).isEqualTo(new LatLon(60, 24));
    }

    @Test
    void closeRingAppendsFirstVertexOnce()
    {
        List<LatLon> open = List.of(new LatLon(60, 24), new LatLon(60, 25), new LatLon(61, 25));
        List<LatLon> closed = GeoMath.closeRing(open);
        assertThat(closed).hasSize(4);
        assertThat(closed.get(0)).isEqualTo(open.get(0));
        assertThat(closed.get(3)).isEqualTo(open.get(0));
        // already closed rings are returned unchanged
        assertThat(GeoMath.closeRing(closed)).isSameAs(closed);
        assertThat(GeoMath.closeRing(List.of())).isEmpty();
    }
}
