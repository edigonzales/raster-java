package ch.so.agi.raster;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import org.junit.jupiter.api.Test;

class CrsCatalogTest {
    // GeoTools WKT1 for the LV95 case used by pointcloud-java's HAG consumer.
    static final String LV95 = """
            PROJCS["CH1903+ / LV95",
              GEOGCS["CH1903+",
                DATUM["CH1903+",
                  SPHEROID["Bessel 1841",6377397.155,299.1528128,AUTHORITY["EPSG","7004"]],
                  TOWGS84[674.374,15.056,405.346,0,0,0,0],AUTHORITY["EPSG","6150"]],
                PRIMEM["Greenwich",0,AUTHORITY["EPSG","8901"]],
                UNIT["degree",0.017453292519943295],
                AXIS["Geodetic longitude",EAST],AXIS["Geodetic latitude",NORTH],AUTHORITY["EPSG","4150"]],
              PROJECTION["Oblique_Mercator",AUTHORITY["EPSG","9815"]],
              PARAMETER["longitude_of_center",7.439583333333333],PARAMETER["latitude_of_center",46.952405555555565],
              PARAMETER["azimuth",90],PARAMETER["scale_factor",1],
              PARAMETER["false_easting",2600000],PARAMETER["false_northing",1200000],
              PARAMETER["rectified_grid_angle",90],UNIT["m",1],
              AXIS["Easting",EAST],AXIS["Northing",NORTH],AUTHORITY["EPSG","2056"]]
            """;

    @Test
    void checksGeoToolsProjectedParametersAndLongitudeFirstAxes() throws IOException {
        // GeoTools 35.1 CRS.decode(..., true) with display labels and optional IDs omitted.
        var catalog = CrsCatalog.load();
        String lonLat = """
                GEOGCS["WGS 84",DATUM["World Geodetic System 1984",SPHEROID["WGS 84",6378137,298.257223563]],
                PRIMEM["Greenwich",0],UNIT["degree",0.017453292519943295],AXIS["Longitude",EAST],AXIS["Latitude",NORTH],
                AUTHORITY["EPSG","4326"]]""";
        assertTrue(catalog.identify(lonLat).horizontalEpsg().isEmpty());
        String mercator = "PROJCS[\"Pseudo-Mercator\"," + lonLat + """
                ,PROJECTION["Popular Visualisation Pseudo Mercator"],PARAMETER["semi_minor",6378137],
                PARAMETER["latitude_of_origin",0],PARAMETER["central_meridian",0],PARAMETER["scale_factor",1],
                PARAMETER["false_easting",0],PARAMETER["false_northing",0],UNIT["m",1],
                AXIS["Easting",EAST],AXIS["Northing",NORTH],AUTHORITY["EPSG","3857"]]""";
        assertEquals(3857, catalog.identify(mercator).horizontalEpsg().orElseThrow());
        for (String changed : new String[]{mercator.replace("6378137", "6378138"),
                mercator.replace("EAST", "WEST"), mercator.replace("\"m\",1", "\"m\",0.3048")}) {
            assertTrue(catalog.identify(changed).horizontalEpsg().isEmpty());
        }
    }

    @Test
    void checksProjectionAxisAndDatumSemanticsBeforeAcceptingLv95() throws IOException {
        CrsCatalog catalog = CrsCatalog.load();
        assertEquals(2056, catalog.identify(LV95).horizontalEpsg().orElseThrow());
        for (String other : new String[]{
                LV95.replace("674.374", "670"),
                LV95.replace("\"Easting\",EAST", "\"Easting\",WEST"),
                LV95.replace("\"Oblique_Mercator\"", "\"Transverse_Mercator\""),
                LV95.replace("\"6150\"", "\"6149\""),
                LV95.replace("\"m\",1", "\"m\",0.3048")
        }) {
            var identity = catalog.identify(other);
            assertTrue(identity.horizontalEpsg().isEmpty());
            assertEquals(other, identity.wkt());
        }
        var unknown = catalog.identify("UNKNOWN[\"opaque\"]");
        assertEquals("UNKNOWN[\"opaque\"]", unknown.wkt());
        assertTrue(unknown.horizontalEpsg().isEmpty());
        assertTrue(unknown.verticalEpsg().isEmpty());
    }

    @Test
    void identifiesLv95WithOlderWkt2ParameterNamesAndChecksTheirSemantics() throws IOException {
        // PROJ 9.4 names parameters 8813 and 8815 differently from the embedded catalogue.
        String wkt = """
                PROJCRS["CH1903+ / LV95",
                  BASEGEOGCRS["CH1903+",DATUM["CH1903+",ELLIPSOID["Bessel 1841",6377397.155,299.1528128,LENGTHUNIT["metre",1]]],
                    PRIMEM["Greenwich",0,ANGLEUNIT["degree",0.0174532925199433]],ID["EPSG",4150]],
                  CONVERSION["Swiss Oblique Mercator 1995",METHOD["Hotine Oblique Mercator (variant B)",ID["EPSG",9815]],
                    PARAMETER["Latitude of projection centre",46.9524055555556,ANGLEUNIT["degree",0.0174532925199433],ID["EPSG",8811]],
                    PARAMETER["Longitude of projection centre",7.43958333333333,ANGLEUNIT["degree",0.0174532925199433],ID["EPSG",8812]],
                    PARAMETER["Azimuth of initial line",90,ANGLEUNIT["degree",0.0174532925199433],ID["EPSG",8813]],
                    PARAMETER["Angle from Rectified to Skew Grid",90,ANGLEUNIT["degree",0.0174532925199433],ID["EPSG",8814]],
                    PARAMETER["Scale factor on initial line",1,SCALEUNIT["unity",1],ID["EPSG",8815]],
                    PARAMETER["Easting at projection centre",2600000,LENGTHUNIT["metre",1],ID["EPSG",8816]],
                    PARAMETER["Northing at projection centre",1200000,LENGTHUNIT["metre",1],ID["EPSG",8817]]],
                  CS[Cartesian,2],AXIS["(E)",east,ORDER[1],LENGTHUNIT["metre",1]],
                  AXIS["(N)",north,ORDER[2],LENGTHUNIT["metre",1]],ID["EPSG",2056]]
                """;
        CrsCatalog catalog = CrsCatalog.load();
        assertEquals(2056, catalog.identify(wkt).horizontalEpsg().orElseThrow());
        for (String other : new String[]{
                wkt.replace("8813", "8814"),
                wkt.replace("Azimuth of initial line\",90", "Azimuth of initial line\",91"),
                wkt.replace("Scale factor on initial line\",1", "Scale factor on initial line\",0.999")
        }) {
            assertTrue(catalog.identify(other).horizontalEpsg().isEmpty());
        }
    }

    @Test
    void requiresCompatibleGeoKeyModelBasisAndUnits() throws IOException {
        CrsCatalog catalog = CrsCatalog.load();
        assertEquals(CrsCatalog.Compatibility.MATCH,
                catalog.compare(keys(1, 4150, 2056, 9001), LV95).horizontal());
        assertEquals(CrsCatalog.Compatibility.UNKNOWN,
                catalog.compare(keys(2, 2056, 0, 0), LV95).horizontal());
        assertEquals(CrsCatalog.Compatibility.UNKNOWN,
                catalog.compare(keys(1, 4326, 2056, 9001), LV95).horizontal());
        assertEquals(CrsCatalog.Compatibility.UNKNOWN,
                catalog.compare(keys(1, 4150, 2056, 9002), LV95).horizontal());
        short[] header = {1, 1, 0, 4, 1024, 0, 1, 1, 2054, 0, 1, 9102,
                2062, (short) GeoKeys.DOUBLES, 3, 0, 3072, 0, 1, 2056};
        assertEquals(CrsCatalog.Compatibility.MATCH, catalog.compare(
                new GeoKeys(header, new double[]{674.374, 15.056, 405.346}, ""), LV95).horizontal());
        assertEquals(CrsCatalog.Compatibility.UNKNOWN, catalog.compare(
                new GeoKeys(header, new double[]{674.374, 15.056, 400.}, ""), LV95).horizontal());
    }

    @Test
    void validatesExplicitWgs84EllipsoidParameters() throws IOException {
        var catalog = CrsCatalog.load();
        short[] keys = {1, 1, 0, 4, 1024, 0, 1, 2, 2048, 0, 1, 4326,
                2057, (short) GeoKeys.DOUBLES, 1, 0, 2059, (short) GeoKeys.DOUBLES, 1, 1};
        var reference = GeoKeys.of(new short[]{1, 1, 1, 2, 1024, 0, 1, 2, 2048, 0, 1, 4326}, new double[0], "");
        assertEquals(CrsCatalog.Compatibility.MATCH, catalog.compare(reference,
                GeoKeys.of(keys, new double[]{6378137, 298.257223563}, "")).horizontal());
        for (double[] params : new double[][]{{6378136, 298.257223563}, {6378137, 298.257222101}}) {
            assertEquals(CrsCatalog.Compatibility.UNKNOWN,
                    catalog.compare(reference, GeoKeys.of(keys, params, "")).horizontal());
        }
    }

    private static GeoKeys keys(int model, int base, int projected, int unit) throws IOException {
        return new GeoKeys(new short[]{1, 1, 1, 4, 1024, 0, 1, (short) model,
                2048, 0, 1, (short) base, 3072, 0, 1, (short) projected, 3076, 0, 1, (short) unit},
                new double[0], "");
    }
}
