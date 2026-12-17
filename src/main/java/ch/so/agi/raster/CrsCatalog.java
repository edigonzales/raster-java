package ch.so.agi.raster;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

/** Optional catalogue for identification and comparison. Raster reads require no catalogue. */
public final class CrsCatalog {
    /** Coordinate system category. */
    public enum Kind {
        /** Projected horizontal coordinates. */
        PROJECTED,
        /** Geographic coordinates. */
        GEOGRAPHIC,
        /** Height or depth. */
        VERTICAL
    }

    /** Outcome of a single CRS component comparison. */
    public enum Compatibility {
        /** Both components resolve to compatible definitions. */
        MATCH,
        /** The definitions conflict. */
        DIFFERENT,
        /** Insufficient evidence for a decision, including absent components. */
        UNKNOWN
    }

    /**
     * Immutable catalogue entry.
     * @param epsg EPSG code
     * @param kind coordinate system category
     * @param name display name
     * @param unit coordinate unit
     * @param axes axis descriptions in declared order
     */
    public record Definition(int epsg, Kind kind, String name, String unit, List<String> axes) {
        /** Copies the list of axes. */
        public Definition {
            axes = List.copyOf(axes);
        }
    }

    /**
     * A declared vertical component may be outside the catalogue.
     * @param wkt original input
     * @param horizontalEpsg identified horizontal code, if any
     * @param verticalEpsg identified vertical code, if any
     * @param verticalDeclared whether a vertical component was recognised, even if unresolved
     */
    public record WktIdentity(String wkt, OptionalInt horizontalEpsg, OptionalInt verticalEpsg,
                              boolean verticalDeclared) {}

    /**
     * When both sides declare heights, UNKNOWN cannot establish vertical compatibility.
     * @param horizontal compatibility of the horizontal components
     * @param vertical compatibility of the vertical components
     * @param bothVerticalDeclared whether both inputs declare a height reference
     */
    public record Comparison(Compatibility horizontal, Compatibility vertical, boolean bothVerticalDeclared) {}

    private record Entry(Definition definition, List<Wkt> templates) {}

    private final Map<Integer, Entry> entries;

    private CrsCatalog(Map<Integer, Entry> entries) {
        this.entries = Map.copyOf(entries);
    }

    /**
     * {@return the immutable embedded catalogue}
     * @throws IOException if the resource is missing or malformed
     */
    public static CrsCatalog load() throws IOException {
        return load(null);
    }

    /**
     * Appends definitions to the embedded catalogue.
     * @param extra additional UTF-8 TSV file, or null for the embedded catalogue alone
     * @return an immutable combined catalogue
     * @throws IOException if a catalogue cannot be read or definitions are invalid or duplicated
     */
    public static CrsCatalog load(Path extra) throws IOException {
        var entries = new HashMap<Integer, Entry>();
        var resource = CrsCatalog.class.getResourceAsStream("/ch/so/agi/raster/crs.tsv");
        if (resource == null) throw new IOException("Missing embedded CRS catalogue");
        try (var reader = new BufferedReader(new InputStreamReader(resource, StandardCharsets.UTF_8))) {
            read(reader, entries, "embedded catalogue");
        }
        if (extra != null) {
            try (var reader = Files.newBufferedReader(extra, StandardCharsets.UTF_8)) {
                read(reader, entries, extra.toString());
            }
        }
        return new CrsCatalog(entries);
    }

    private static void read(BufferedReader reader, Map<Integer, Entry> entries, String source) throws IOException {
        int lineNumber = 0;
        for (String line; (line = reader.readLine()) != null;) {
            lineNumber++;
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] fields = line.split("\t", -1);
            try {
                if (fields.length < 6) throw new IllegalArgumentException("Expected six or more TSV columns");
                int code = Integer.parseInt(fields[0]);
                Kind kind = Kind.valueOf(fields[1]);
                List<String> axes = List.of(fields[3].split(",", -1));
                if (code <= 0 || fields[2].isBlank() || fields[4].isBlank()
                        || axes.size() != (kind == Kind.VERTICAL ? 1 : 2)
                        || axes.stream().anyMatch(String::isBlank)) {
                    throw new IllegalArgumentException("Invalid CRS definition");
                }
                var templates = new ArrayList<Wkt>();
                for (int i = 5; i < fields.length; i++) {
                    Wkt wkt = Wkt.parse(fields[i]);
                    if (kind(wkt) != kind || wkt.declaresOtherEpsg(code)) {
                        throw new IllegalArgumentException("WKT type or EPSG identifier differs from definition");
                    }
                    templates.add(wkt);
                }
                var definition = new Definition(code, kind, fields[4], fields[2], axes);
                if (entries.putIfAbsent(code, new Entry(definition, List.copyOf(templates))) != null) {
                    throw new IllegalArgumentException("Duplicate EPSG code " + code);
                }
            } catch (IllegalArgumentException e) {
                throw new IOException("Invalid CRS catalogue " + source + " at line " + lineNumber, e);
            }
        }
    }

    /**
     * {@return the definition, empty if unknown}
     * @param epsg EPSG code to look up
     */
    public Optional<Definition> resolve(int epsg) {
        Entry entry = entries.get(epsg);
        return entry == null ? Optional.empty() : Optional.of(entry.definition);
    }

    /**
     * Identifies supported WKT forms conservatively. Unsupported definitions retain their text.
     * @param text WKT describing query coordinates
     * @return identification of the individual components where possible
     */
    public WktIdentity identify(String text) {
        OptionalInt horizontal = OptionalInt.empty();
        OptionalInt vertical = OptionalInt.empty();
        int verticalCount = 0;
        try {
            Wkt root = Wkt.parse(text);
            boolean compound = root.keyword().equals("COMPD_CS") || root.keyword().equals("COMPOUNDCRS");
            List<Wkt> components = compound ? root.children() : List.of(root);
            int horizontalCount = 0;
            for (Wkt component : components) {
                Kind kind = kind(component);
                if (verticalComponent(component)) {
                    verticalCount++;
                    if (kind == Kind.VERTICAL) vertical = identify(component, kind);
                } else if (kind != null) {
                    horizontalCount++;
                    horizontal = identify(component, kind);
                }
            }
            if (horizontalCount != 1) horizontal = OptionalInt.empty();
            if (verticalCount != 1) vertical = OptionalInt.empty();
        } catch (IllegalArgumentException unsupported) {
            // Preserve syntax and unsupported definitions for the caller.
        }
        return new WktIdentity(text, horizontal, vertical, verticalCount != 0);
    }

    private static boolean verticalComponent(Wkt component) {
        return switch (component.keyword()) {
            case "VERT_CS", "VERTCRS", "VERTICALCRS", "VERTCS" -> true;
            // Only the source of a bound CRS describes the input. Do not infer a match
            // from the transformation target or from the untransformed source alone.
            case "BOUNDCRS" -> component.children().stream().filter(node -> node.keyword().equals("SOURCECRS"))
                    .flatMap(node -> node.children().stream()).anyMatch(CrsCatalog::verticalComponent);
            default -> false;
        };
    }

    private OptionalInt identify(Wkt candidate, Kind kind) {
        int match = 0;
        for (Entry entry : entries.values()) {
            if (entry.definition.kind != kind) continue;
            int code = entry.definition.epsg;
            if (entry.templates.stream().noneMatch(wkt -> candidate.equivalent(wkt, code))) continue;
            if (match != 0) return OptionalInt.empty();
            match = code;
        }
        return match == 0 ? OptionalInt.empty() : OptionalInt.of(match);
    }

    /**
     * Checks horizontal and vertical compatibility independently.
     * @param keys raster GeoKeys
     * @param wkt WKT describing query coordinates
     * @return comparison without transforming any coordinates
     */
    public Comparison compare(GeoKeys keys, String wkt) {
        WktIdentity identity = identify(wkt);
        return new Comparison(compare(known(keys, keys.horizontalEpsg(), horizontalKind(keys)), identity.horizontalEpsg),
                compare(known(keys, keys.verticalEpsg(), Kind.VERTICAL), identity.verticalEpsg),
                verticalDeclared(keys) && identity.verticalDeclared);
    }

    /**
     * Checks horizontal and vertical compatibility independently.
     * @param first source GeoKeys
     * @param second target GeoKeys
     * @return comparison without transforming any coordinates
     */
    public Comparison compare(GeoKeys first, GeoKeys second) {
        return new Comparison(
                compare(known(first, first.horizontalEpsg(), horizontalKind(first)),
                        known(second, second.horizontalEpsg(), horizontalKind(second))),
                compare(known(first, first.verticalEpsg(), Kind.VERTICAL),
                        known(second, second.verticalEpsg(), Kind.VERTICAL)),
                verticalDeclared(first) && verticalDeclared(second));
    }

    private static boolean verticalDeclared(GeoKeys keys) {
        return keys.shortValue(GeoKeys.VERTICAL).orElse(0) != 0;
    }

    private static Kind horizontalKind(GeoKeys keys) {
        return switch (keys.shortValue(GeoKeys.MODEL).orElse(0)) {
            case 0, 1 -> Kind.PROJECTED;
            case 2 -> Kind.GEOGRAPHIC;
            default -> null;
        };
    }

    private OptionalInt known(GeoKeys keys, OptionalInt code, Kind kind) {
        if (code.isEmpty()) return code;
        Entry entry = entries.get(code.getAsInt());
        return entry != null && entry.definition.kind == kind && consistent(keys, entry) ? code : OptionalInt.empty();
    }

    private static Compatibility compare(OptionalInt first, OptionalInt second) {
        if (first.isEmpty() || second.isEmpty()) return Compatibility.UNKNOWN;
        return first.equals(second) ? Compatibility.MATCH : Compatibility.DIFFERENT;
    }

    private static boolean consistent(GeoKeys keys, Entry entry) {
        Kind kind = entry.definition.kind;
        for (int key : keys.entries().keySet()) {
            int value = keys.shortValue(key).orElse(-1);
            if (value == 0) continue;
            if (kind == Kind.VERTICAL) {
                if (key == 4098 && !containsChildCode(entry.templates, value, "VERT_DATUM", "VDATUM")) return false;
                if (key == 4099 && !(value == 9001 && entry.definition.unit.equalsIgnoreCase("metre"))) return false;
            } else if (key == GeoKeys.GEODETIC && kind == Kind.PROJECTED) {
                if (!containsChildCode(entry.templates, value, "GEOGCS", "BASEGEOGCRS", "BASEGEODCRS")) return false;
            } else if (key == 3076 && kind == Kind.PROJECTED) {
                if (!(value == 9001 && entry.definition.unit.equalsIgnoreCase("metre"))) return false;
            } else if (key == 2054) {
                if (value != 9102 && value != 9122) return false;
                if (kind == Kind.GEOGRAPHIC ? !entry.definition.unit.equalsIgnoreCase("degree") : !baseUsesDegrees(entry)) {
                    return false;
                }
            } else if ((key == 2057 || key == 2059) && entry.definition.epsg == 4326) {
                // GDAL GeoTIFF 1.0 repeats the WGS 84 ellipsoid in metres and inverse flattening.
                if (keys.doubles(key)[0] != (key == 2057 ? 6378137 : 298.257223563)) return false;
            } else if (key == 2062 && entry.definition.epsg == 2056) {
                if (!Wkt.compatibleLv95Shift(keys.doubles(key))) return false;
            } else if ((key >= 2050 && key <= 2062) || (key >= 3074 && key <= 3096)) {
                // A registered code alone cannot verify an explicit definition parameter.
                return false;
            }
        }
        return true;
    }

    private static boolean containsChildCode(List<Wkt> templates, int code, String... keywords) {
        List<String> names = List.of(keywords);
        return templates.stream().flatMap(wkt -> wkt.children().stream())
                .anyMatch(wkt -> names.contains(wkt.keyword()) && wkt.epsg() == code);
    }

    private static boolean baseUsesDegrees(Entry entry) {
        double degree = Math.PI / 180;
        return entry.templates.stream().flatMap(wkt -> wkt.children().stream())
                .filter(wkt -> wkt.keyword().equals("GEOGCS") || wkt.keyword().equals("BASEGEOGCRS"))
                .flatMap(wkt -> wkt.children().stream())
                .filter(wkt -> wkt.keyword().equals("UNIT") || wkt.keyword().equals("ANGLEUNIT"))
                .anyMatch(wkt -> wkt.arguments().size() >= 2 && wkt.arguments().get(1) instanceof BigDecimal factor
                        && Math.abs(factor.doubleValue() - degree) <= 8 * Math.ulp(degree));
    }

    private static Kind kind(Wkt wkt) {
        return switch (wkt.keyword()) {
            case "PROJCS" -> Kind.PROJECTED;
            case "GEOGCS" -> Kind.GEOGRAPHIC;
            case "VERT_CS" -> Kind.VERTICAL;
            case "PROJCRS" -> coordinateSystem(wkt, "CARTESIAN", 2) ? Kind.PROJECTED : null;
            case "GEOGCRS", "GEODCRS" -> coordinateSystem(wkt, "ELLIPSOIDAL", 2) ? Kind.GEOGRAPHIC : null;
            case "VERTCRS" -> coordinateSystem(wkt, "VERTICAL", 1) ? Kind.VERTICAL : null;
            default -> null;
        };
    }

    private static boolean coordinateSystem(Wkt wkt, String type, int dimensions) {
        List<Wkt> systems = wkt.children().stream().filter(node -> node.keyword().equals("CS")).toList();
        return systems.size() == 1 && systems.getFirst().arguments().equals(List.of(type, BigDecimal.valueOf(dimensions)));
    }
}
