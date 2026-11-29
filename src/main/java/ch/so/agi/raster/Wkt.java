package ch.so.agi.raster;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Syntax and structural comparison for the CRS forms in the small catalogue. */
record Wkt(String keyword, List<Object> arguments) {
    private static final Set<String> DESCRIPTIVE = Set.of("USAGE", "SCOPE", "AREA", "BBOX", "REMARK");
    private static final Set<String> DISPLAY_LABEL = Set.of("PROJCS", "PROJCRS", "GEOGCS", "GEOGCRS",
            "GEODCRS", "BASEGEOGCRS", "BASEGEODCRS", "VERT_CS", "VERTCRS", "CONVERSION", "AXIS",
            "UNIT", "ANGLEUNIT", "LENGTHUNIT", "SCALEUNIT", "SPHEROID", "ELLIPSOID", "PRIMEM");
    private static final List<BigDecimal> LV95_SHIFT = List.of(new BigDecimal("674.374"), new BigDecimal("15.056"),
            new BigDecimal("405.346"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);

    static Wkt parse(String input) {
        var parser = new Parser(input);
        Object value = parser.value(0);
        parser.space();
        if (!(value instanceof Wkt node) || parser.position != input.length()) throw parser.invalid();
        return node;
    }

    List<Wkt> children() {
        return arguments.stream().filter(Wkt.class::isInstance).map(Wkt.class::cast).toList();
    }

    private List<Wkt> structure(boolean optionalLv95Shift) {
        return children().stream().filter(node -> !node.identifier() && !DESCRIPTIVE.contains(node.keyword))
                .filter(node -> !optionalLv95Shift || !node.keyword.equals("TOWGS84"))
                .sorted(Comparator.comparing(Wkt::keyword).thenComparing(node ->
                        node.keyword.equals("PARAMETER") ? node.parameter() : ""))
                .toList();
    }

    private String parameter() {
        if (arguments.isEmpty() || !(arguments.getFirst() instanceof String name)) return "";
        String normalized = label(name);
        // Older PROJ versions use these names for the same EPSG parameters.
        if (normalized.equals("azimuth of initial line") && epsg() == 8813) return "azimuth at projection centre";
        if (normalized.equals("scale factor on initial line") && epsg() == 8815) return "scale factor at projection centre";
        return normalized;
    }

    private boolean identifier() {
        return keyword.equals("ID") || keyword.equals("AUTHORITY");
    }

    boolean declaresOtherEpsg(int code) {
        for (Wkt child : children()) {
            if (child.identifier() && !child.arguments.isEmpty()
                    && "EPSG".equalsIgnoreCase(child.arguments.getFirst().toString())
                    && (child.arguments.size() < 2
                    || new BigDecimal(child.arguments.get(1).toString()).compareTo(BigDecimal.valueOf(code)) != 0)) {
                return true;
            }
        }
        return false;
    }

    int epsg() {
        for (Wkt child : children()) {
            if (child.identifier() && child.arguments.size() >= 2
                    && "EPSG".equalsIgnoreCase(child.arguments.getFirst().toString())) {
                try {
                    return new BigDecimal(child.arguments.get(1).toString()).intValueExact();
                } catch (IllegalArgumentException | ArithmeticException invalid) {
                    return 0;
                }
            }
        }
        return 0;
    }

    boolean equivalent(Wkt reference, int code) {
        return equivalent(reference, code, keyword.equals("PROJCS"));
    }

    private boolean equivalent(Wkt reference, int code, boolean wkt1) {
        if (!keyword.equals(reference.keyword)) return false;
        List<Wkt> authorities = children().stream().filter(Wkt::identifier).toList();
        if (!authorities.isEmpty()) {
            List<Wkt> known = reference.children().stream().filter(Wkt::identifier).toList();
            if (!authorities.equals(known)) return false;
        }
        List<Object> values = arguments.stream().filter(arg -> !(arg instanceof Wkt)).toList();
        List<Object> expected = reference.arguments.stream().filter(arg -> !(arg instanceof Wkt)).toList();
        if (values.size() != expected.size()) return false;
        double centre = lv95Centre(code);
        for (int i = 0; i < values.size(); i++) {
            Object a = values.get(i);
            Object b = expected.get(i);
            if (a instanceof String left && b instanceof String right) {
                if (i == 0 && DISPLAY_LABEL.contains(keyword)) continue;
                if (i == 0 && keyword.equals("PARAMETER")) {
                    if (!parameter().equals(reference.parameter())) return false;
                } else if (!label(left).equals(label(right))) return false;
            } else if (a instanceof BigDecimal left && b instanceof BigDecimal right) {
                if (Double.isNaN(centre)) {
                    if (left.compareTo(right) != 0) return false;
                } else if (!(Math.abs(left.doubleValue() - centre) <= 8 * Math.ulp(centre))) return false;
            } else {
                return false;
            }
        }
        boolean lv95Datum = wkt1 && code == 2056 && keyword.equals("DATUM") && parameter().equals("ch1903+");
        if (lv95Datum) {
            List<Wkt> shifts = children().stream().filter(node -> node.keyword.equals("TOWGS84")).toList();
            if (!shifts.isEmpty() && (shifts.size() != 1 || !shifts.getFirst().arguments.equals(LV95_SHIFT))) {
                return false;
            }
        }
        List<Wkt> children = structure(lv95Datum);
        List<Wkt> canonical = reference.structure(lv95Datum);
        if (children.size() != canonical.size()) return false;
        for (int i = 0; i < children.size(); i++) {
            if (!children.get(i).equivalent(canonical.get(i), code, wkt1)) return false;
        }
        return true;
    }

    private double lv95Centre(int code) {
        if (code == 2056 && keyword.equals("PARAMETER")) {
            return switch (parameter()) {
                case "latitude of center", "latitude of projection centre" -> 46.952405555555565;
                case "longitude of center", "longitude of projection centre" -> 7.439583333333333;
                default -> Double.NaN;
            };
        }
        return Double.NaN;
    }

    static boolean compatibleLv95Shift(double[] values) {
        if (values.length != 3 && values.length != 7) return false;
        for (int i = 0; i < values.length; i++) {
            if (values[i] != LV95_SHIFT.get(i).doubleValue()) return false;
        }
        return true;
    }

    private static String label(String value) {
        return value.replace('_', ' ').strip().toLowerCase(Locale.ROOT);
    }

    private static final class Parser {
        private final String input;
        private int position;

        Parser(String input) {
            this.input = input;
        }

        private Object value(int depth) {
            if (depth > 32) throw invalid();
            space();
            if (take('"')) {
                var quoted = new StringBuilder();
                while (position < input.length()) {
                    char ch = input.charAt(position++);
                    if (ch == '"' && !take('"')) return quoted.toString();
                    quoted.append(ch);
                }
                throw invalid();
            }
            int start = position;
            while (position < input.length()) {
                char c = input.charAt(position);
                if (Character.isWhitespace(c) || c == ',' || c == '[' || c == ']' || c == '(' || c == ')') break;
                position++;
            }
            if (start == position) throw invalid();
            String token = input.substring(start, position);
            space();
            char close = take('[') ? ']' : take('(') ? ')' : 0;
            if (close != 0) {
                var arguments = new ArrayList<>();
                do {
                    arguments.add(value(depth + 1));
                    space();
                } while (take(','));
                if (!take(close)) throw invalid();
                return new Wkt(token.toUpperCase(Locale.ROOT), List.copyOf(arguments));
            }
            char first = token.charAt(0);
            if (first == '.' || first == '+' || first == '-' || Character.isDigit(first)) {
                return new BigDecimal(token).stripTrailingZeros();
            }
            return token.toUpperCase(Locale.ROOT);
        }

        private void space() {
            while (position < input.length() && Character.isWhitespace(input.charAt(position))) position++;
        }

        private boolean take(char expected) {
            if (position >= input.length() || input.charAt(position) != expected) return false;
            position++;
            return true;
        }

        private IllegalArgumentException invalid() {
            return new IllegalArgumentException("Invalid or unsupported WKT at character " + position);
        }
    }
}
