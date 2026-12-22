package com.zboard.extension.calc;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * Pure-Java, 100% offline recursive-descent arithmetic evaluator for Z-Board.
 * Normalizes commas (1,000 -> 1000), Unicode operators (×, ÷, −, –, —),
 * digit-x-digit multiplication (98x2 -> 98*2), and optional trailing '=' (98+1= -> 99).
 * Supports +, -, *, /, ^, parentheses, postfix % (200*18% -> 36, 100+10% -> 110, 200-10% -> 180),
 * and binary modulo % (17%5 -> 2).
 */
public final class ZBoardCalculatorEngine {
    private static final int MAX_TAIL_CHARS = 64;
    private static final int SCALE = 6;
    private static final MathContext MC = new MathContext(16, RoundingMode.HALF_UP);

    private ZBoardCalculatorEngine() {}

    public static final class CalcResult {
        public final String expression;
        public final String formattedValue;
        public final BigDecimal value;

        public CalcResult(String expression, String formattedValue, BigDecimal value) {
            this.expression = expression;
            this.formattedValue = formattedValue;
            this.value = value;
        }
    }

    /**
     * Evaluates the trailing arithmetic expression in {@code textBeforeCursor}.
     * Returns {@code null} if no valid multi-token expression is found or on error.
     */
    public static CalcResult evaluateTrailing(String textBeforeCursor) {
        if (textBeforeCursor == null || textBeforeCursor.isEmpty()) return null;

        String tail = textBeforeCursor.length() > MAX_TAIL_CHARS
                ? textBeforeCursor.substring(textBeforeCursor.length() - MAX_TAIL_CHARS)
                : textBeforeCursor;

        // Trim trailing whitespace and remember optional single '='
        String trimmed = tail.trim();
        int rawExprEnd = tail.length();
        while (rawExprEnd > 0 && Character.isWhitespace(tail.charAt(rawExprEnd - 1))) {
            rawExprEnd--;
        }
        boolean hadEquals = false;
        if (trimmed.endsWith("=")) {
            hadEquals = true;
            trimmed = trimmed.substring(0, trimmed.length() - 1).trim();
        }
        if (trimmed.isEmpty()) return null;

        // Extract trailing contiguous raw expression characters (including Unicode ops & commas)
        int start = trimmed.length();
        while (start > 0 && isRawExprChar(trimmed.charAt(start - 1))) {
            start--;
        }
        String rawExpr = trimmed.substring(start).trim();
        if (rawExpr.isEmpty()) return null;

        String expr = normalizeExpression(rawExpr);
        if (expr.isEmpty()) return null;

        // Reject lone numbers or lone negatives (-42) unless a real operator is present
        if (!containsMeaningfulOperator(expr)) {
            return null;
        }

        try {
            Parser p = new Parser(expr);
            BigDecimal result = p.parseExpression();
            p.skipSpaces();
            if (!p.isEnd()) return null;
            if (!p.hadOperator) return null;

            BigDecimal rounded = result.setScale(SCALE, RoundingMode.HALF_UP).stripTrailingZeros();
            if (rounded.compareTo(BigDecimal.ZERO) == 0) {
                rounded = BigDecimal.ZERO;
            }
            String matched = hadEquals ? rawExpr + "=" : rawExpr;
            return new CalcResult(matched, rounded.toPlainString(), rounded);
        } catch (ArithmeticException | IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean isRawExprChar(char c) {
        return (c >= '0' && c <= '9')
                || c == '.' || c == ',' || c == '+' || c == '-' || c == '*' || c == '/'
                || c == '^' || c == '%' || c == '(' || c == ')' || c == ' '
                || c == '×' || c == '÷' || c == '−' || c == '–' || c == '—'
                || c == 'x' || c == 'X';
    }

    private static String normalizeExpression(String raw) {
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == ',') {
                // Strip commas inside numbers (e.g., 1,000 -> 1000)
                if (i > 0 && i + 1 < raw.length()
                        && Character.isDigit(raw.charAt(i - 1))
                        && Character.isDigit(raw.charAt(i + 1))) {
                    continue;
                }
                sb.append(c);
            } else if (c == '×') {
                sb.append('*');
            } else if ((c == 'x' || c == 'X')
                    && i > 0 && i + 1 < raw.length()
                    && Character.isDigit(raw.charAt(i - 1))
                    && Character.isDigit(raw.charAt(i + 1))) {
                sb.append('*');
            } else if (c == '÷') {
                sb.append('/');
            } else if (c == '−' || c == '–' || c == '—') {
                sb.append('-');
            } else {
                sb.append(c);
            }
        }
        return sb.toString().trim();
    }

    private static boolean containsMeaningfulOperator(String expr) {
        for (int i = 0; i < expr.length(); i++) {
            char c = expr.charAt(i);
            if (c == '+' || c == '*' || c == '/' || c == '^' || c == '%') {
                return true;
            }
            if (c == '-' && i > 0) {
                char prev = expr.charAt(i - 1);
                if (Character.isDigit(prev) || prev == ')' || prev == '%') {
                    return true;
                }
            }
        }
        return false;
    }

    private static final class Parser {
        private final String s;
        private int pos;
        boolean hadOperator;

        Parser(String s) {
            this.s = s;
        }

        boolean isEnd() {
            return pos >= s.length();
        }

        void skipSpaces() {
            while (pos < s.length() && s.charAt(pos) == ' ') pos++;
        }

        char peek() {
            return pos < s.length() ? s.charAt(pos) : '\0';
        }

        BigDecimal parseExpression() {
            BigDecimal left = parseTerm();
            while (true) {
                skipSpaces();
                char c = peek();
                if (c == '+' || c == '-') {
                    pos++;
                    hadOperator = true;
                    TermResult right = parseTermWithPercentFlag();
                    if (right.isPercent) {
                        BigDecimal delta = left.multiply(right.value, MC);
                        left = (c == '+') ? left.add(delta, MC) : left.subtract(delta, MC);
                    } else {
                        left = (c == '+') ? left.add(right.value, MC) : left.subtract(right.value, MC);
                    }
                } else {
                    break;
                }
            }
            return left;
        }

        BigDecimal parseTerm() {
            return parseTermWithPercentFlag().value;
        }

        private TermResult parseTermWithPercentFlag() {
            FactorResult first = parsePowerWithPercentFlag();
            BigDecimal left = first.value;
            boolean singlePercent = first.isPercent;
            while (true) {
                skipSpaces();
                char c = peek();
                if (c == '*' || c == '/') {
                    pos++;
                    hadOperator = true;
                    singlePercent = false;
                    BigDecimal right = parsePowerWithPercentFlag().value;
                    if (c == '*') {
                        left = left.multiply(right, MC);
                    } else {
                        if (right.compareTo(BigDecimal.ZERO) == 0) {
                            throw new ArithmeticException("Division by zero");
                        }
                        left = left.divide(right, MC);
                    }
                } else if (c == '%') {
                    int saved = pos;
                    pos++;
                    skipSpaces();
                    char next = peek();
                    if (Character.isDigit(next) || next == '(' || next == '.') {
                        hadOperator = true;
                        singlePercent = false;
                        BigDecimal right = parsePowerWithPercentFlag().value;
                        if (right.compareTo(BigDecimal.ZERO) == 0) {
                            throw new ArithmeticException("Modulo by zero");
                        }
                        left = left.remainder(right, MC);
                    } else {
                        pos = saved;
                        break;
                    }
                } else {
                    break;
                }
            }
            return new TermResult(left, singlePercent);
        }

        private FactorResult parsePowerWithPercentFlag() {
            FactorResult base = parseUnaryWithPercentFlag();
            skipSpaces();
            if (peek() == '^') {
                pos++;
                hadOperator = true;
                BigDecimal exp = parsePowerWithPercentFlag().value;
                double d = Math.pow(base.value.doubleValue(), exp.doubleValue());
                if (Double.isNaN(d) || Double.isInfinite(d)) {
                    throw new ArithmeticException("Invalid power");
                }
                return new FactorResult(BigDecimal.valueOf(d), false);
            }
            return base;
        }

        private FactorResult parseUnaryWithPercentFlag() {
            skipSpaces();
            char c = peek();
            if (c == '+') {
                pos++;
                return parseUnaryWithPercentFlag();
            }
            if (c == '-') {
                pos++;
                FactorResult inner = parseUnaryWithPercentFlag();
                return new FactorResult(inner.value.negate(), inner.isPercent);
            }
            return parsePrimaryWithPercentFlag();
        }

        private FactorResult parsePrimaryWithPercentFlag() {
            skipSpaces();
            BigDecimal value;
            if (peek() == '(') {
                pos++;
                value = parseExpression();
                skipSpaces();
                if (peek() != ')') throw new IllegalArgumentException("Missing ')'");
                pos++;
            } else {
                value = parseNumber();
            }

            boolean isPercent = false;
            skipSpaces();
            if (peek() == '%') {
                int saved = pos;
                pos++;
                skipSpaces();
                char next = peek();
                if (Character.isDigit(next) || next == '(' || next == '.') {
                    pos = saved;
                } else {
                    hadOperator = true;
                    isPercent = true;
                    value = value.divide(BigDecimal.valueOf(100), MC);
                }
            }
            return new FactorResult(value, isPercent);
        }

        private BigDecimal parseNumber() {
            skipSpaces();
            int start = pos;
            boolean dot = false;
            while (!isEnd()) {
                char c = s.charAt(pos);
                if (Character.isDigit(c)) {
                    pos++;
                } else if (c == '.' && !dot) {
                    dot = true;
                    pos++;
                } else {
                    break;
                }
            }
            if (pos == start) throw new IllegalArgumentException("Expected number");
            return new BigDecimal(s.substring(start, pos));
        }
    }

    private static final class FactorResult {
        final BigDecimal value;
        final boolean isPercent;
        FactorResult(BigDecimal value, boolean isPercent) {
            this.value = value;
            this.isPercent = isPercent;
        }
    }

    private static final class TermResult {
        final BigDecimal value;
        final boolean isPercent;
        TermResult(BigDecimal value, boolean isPercent) {
            this.value = value;
            this.isPercent = isPercent;
        }
    }
}
