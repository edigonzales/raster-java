package ch.so.agi.raster;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleBinaryOperator;
import java.util.function.DoubleUnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parse once. Each evaluation uses its own window arrays and no per-pixel objects. */
final class RasterFormula implements RasterWriter.Tiles {
    private interface Node {
        double value(RasterSamples[] windows, int pixel);
    }

    private final List<RasterSource> sources = new ArrayList<>();
    private final Node root;

    RasterFormula(String expression, Map<String, ? extends RasterSource> inputs) {
        var parser = new Parser(expression, inputs);
        root = parser.expression(1, 0);
        if (!parser.token.isEmpty()) throw parser.error("Unexpected token");
        if (sources.isEmpty() || parser.used.size() != inputs.size()) {
            throw new IllegalArgumentException("Formula must reference at least one raster and use every input");
        }
    }

    List<RasterSource> sources() {
        return sources;
    }

    @Override
    public RasterSamples read(int x, int y, int width, int height) throws IOException {
        int count = new RasterGrid.Window(x, y, width, height).sampleCount(1);
        var windows = new RasterSamples[sources.size()];
        for (int i = 0; i < windows.length; i++) windows[i] = sources.get(i).readBands(x, y, width, height);
        var result = new RasterSamples(SampleType.Float64, count);
        double[] values = result.doubles();
        for (int i = 0; i < count; i++) values[i] = root.value(windows, i);
        return result;
    }

    private static final Pattern TOKEN = Pattern.compile(
            "[A-Za-z_][A-Za-z_0-9]*|(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?|<=|>=|==|!=|&&|\\|\\||.");

    private final class Parser {
        final Map<String, ? extends RasterSource> inputs;
        final java.util.Set<String> used = new java.util.HashSet<>();
        final Matcher matcher;
        String token;
        int position;
        int nodes;

        Parser(String expression, Map<String, ? extends RasterSource> inputs) {
            this.inputs = inputs;
            matcher = TOKEN.matcher(expression);
            advance();
        }

        IllegalArgumentException error(String message) {
            return new IllegalArgumentException(message + " at formula position " + (position + 1));
        }

        String advance() {
            String old = token;
            do {
                if (!matcher.find()) {
                    position = matcher.regionEnd();
                    token = "";
                    return old;
                }
                position = matcher.start();
                token = matcher.group();
            } while (token.isBlank());
            return old;
        }

        boolean take(String expected) {
            if (!token.equals(expected)) return false;
            advance();
            return true;
        }

        void expect(String expected) {
            if (!take(expected)) throw error("Expected " + expected);
        }

        Node expression(int minimum, int depth) {
            if (depth > 128 || ++nodes > 128) throw error("Formula too complex");
            Node left;
            if (take("(")) {
                nodes--;
                left = expression(1, depth + 1);
                expect(")");
            } else if (take("-")) {
                left = unary(expression(6, depth + 1), a -> -a);
            } else if (take("+")) {
                left = expression(6, depth + 1);
            } else if (take("!")) {
                left = unary(expression(6, depth + 1), a -> a == 0 ? 1 : 0);
            } else if (token.isEmpty()) {
                throw error("Expected operand");
            } else if (Character.isLetter(token.charAt(0)) || token.startsWith("_")) {
                String name = advance();
                left = take("(") ? function(name, depth + 1) : input(name);
            } else {
                double constant;
                try {
                    constant = Double.parseDouble(token);
                } catch (NumberFormatException e) {
                    throw error("Expected operand");
                }
                if (!Double.isFinite(constant)) throw error("Expected finite number");
                advance();
                left = (w, p) -> constant;
            }
            while (true) {
                int precedence = switch (token) {
                    case "||" -> 1;
                    case "&&" -> 2;
                    case "==", "!=", "<", ">", "<=", ">=" -> 3;
                    case "+", "-" -> 4;
                    case "*", "/", "%" -> 5;
                    case "^" -> 6;
                    default -> 0;
                };
                if (precedence < minimum) return left;
                if (++nodes > 128) throw error("Formula too complex");
                String op = advance();
                Node right = expression(op.equals("^") ? precedence : precedence + 1, depth + 1);
                left = binary(op, left, right);
            }
        }

        Node input(String name) {
            var source = inputs.get(name);
            if (source == null) throw error("Unknown raster " + name);
            used.add(name);
            int band;
            if (take("[")) {
                try {
                    band = Integer.parseUnsignedInt(token);
                } catch (NumberFormatException e) {
                    throw error("Expected band index");
                }
                advance();
                expect("]");
            } else band = 0;
            var metadata = source.metadata();
            int bands = metadata.bandCount();
            if (band < 0 || band >= bands) throw error("Invalid band for " + name);
            if (!sources.contains(source)) sources.add(source);
            int slot = sources.indexOf(source);
            return (w, p) -> {
                double value = w[slot].value(p * bands + band);
                return w[slot].validPixel(p) && metadata.isValidSample(value) ? value : Double.NaN;
            };
        }

        Node function(String name, int depth) {
            if (name.equals("nodata")) {
                expect(")");
                return (w, p) -> Double.NaN;
            }
            Node a = expression(1, depth);
            Node result;
            if (name.equals("if")) {
                expect(",");
                Node b = expression(1, depth);
                expect(",");
                Node c = expression(1, depth);
                result = (w, p) -> {
                    double condition = a.value(w, p);
                    return Double.isNaN(condition) ? Double.NaN : (condition == 0 ? c : b).value(w, p);
                };
            } else if (name.equals("min") || name.equals("max") || name.equals("pow")) {
                expect(",");
                result = binary(name, a, expression(1, depth));
            } else if (name.equals("isNoData")) {
                result = (w, p) -> Double.isNaN(a.value(w, p)) ? 1 : 0;
            } else {
                result = unary(a, switch (name) {
                    case "abs" -> Math::abs;
                    case "sqrt" -> Math::sqrt;
                    case "log" -> Math::log;
                    case "exp" -> Math::exp;
                    case "round" -> Math::rint;
                    case "ceil" -> Math::ceil;
                    case "floor" -> Math::floor;
                    case "sin" -> Math::sin;
                    case "cos" -> Math::cos;
                    case "tan" -> Math::tan;
                    default -> throw error("Unknown function " + name);
                });
            }
            expect(")");
            return result;
        }
    }

    private static Node unary(Node input, DoubleUnaryOperator operator) {
        return (w, p) -> {
            double a = input.value(w, p);
            double value = Double.isNaN(a) ? Double.NaN : operator.applyAsDouble(a);
            return Double.isFinite(value) ? value : Double.NaN;
        };
    }

    private static Node binary(String op, Node left, Node right) {
        DoubleBinaryOperator operator = switch (op) {
            case "+" -> (a, b) -> a + b;
            case "-" -> (a, b) -> a - b;
            case "*" -> (a, b) -> a * b;
            case "/" -> (a, b) -> a / b;
            case "%" -> (a, b) -> a % b;
            case "^", "pow" -> Math::pow;
            case "min" -> Math::min;
            case "max" -> Math::max;
            case "<" -> (a, b) -> a < b ? 1 : 0;
            case ">" -> (a, b) -> a > b ? 1 : 0;
            case "<=" -> (a, b) -> a <= b ? 1 : 0;
            case ">=" -> (a, b) -> a >= b ? 1 : 0;
            case "==" -> (a, b) -> a == b ? 1 : 0;
            case "!=" -> (a, b) -> a != b ? 1 : 0;
            case "&&" -> (a, b) -> a != 0 && b != 0 ? 1 : 0;
            case "||" -> (a, b) -> a != 0 || b != 0 ? 1 : 0;
            default -> throw new AssertionError(op);
        };
        return (w, p) -> {
            double a = left.value(w, p), b = right.value(w, p);
            if (Double.isNaN(a) || Double.isNaN(b)) return Double.NaN;
            double value = operator.applyAsDouble(a, b);
            return Double.isFinite(value) ? value : Double.NaN;
        };
    }
}
