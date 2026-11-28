package ch.so.agi.raster;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import org.junit.jupiter.api.Test;

class CrsCatalogTest {
    // GeoTools WKT1 for the LV95 case used by pointcloud-java's HAG consumer.
    private static final String LV95 = """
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

    private static GeoKeys keys(int model, int base, int projected, int unit) throws IOException {
        return new GeoKeys(new short[]{1, 1, 1, 4, 1024, 0, 1, (short) model,
                2048, 0, 1, (short) base, 3072, 0, 1, (short) projected, 3076, 0, 1, (short) unit},
                new double[0], "");
    }
}
