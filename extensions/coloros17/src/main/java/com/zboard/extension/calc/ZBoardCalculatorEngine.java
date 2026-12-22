package com.zboard.extension.calc;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * Pure-Java, 100% offline recursive-descent arithmetic evaluator for Z-Board.
 * Supports +, -, *, /, ^, parentheses, postfix % (e.g. 200*18% -> 36, 100+10% -> 100.1),
 * binary modulo % (e.g. 17%5 -> 2), and optional trailing '='.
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

        // Trim trailing whitespace and optional single '='
        String trimmed = tail.trim();
        boolean hadEquals = false;
        if (trimmed.endsWith("=")) {
            hadEquals = true;
            trimmed = trimmed.substring(0, trimmed.length() - 1).trim();
        }
        if (trimmed.isEmpty()) return null;

        // Extract trailing contiguous expression characters
        int start = trimmed.length();
        while (start > 0 && isExprChar(trimmed.charAt(start - 1))) {
            start--;
        }
        String expr = trimmed.substring(start).trim();
        if (expr.isEmpty()) return null;

        // Require at least one binary operator or postfix '%' so plain numbers / lone negatives return null
        if (!containsMeaningfulOperator(expr) && !hadEquals) {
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
            return new CalcResult(expr, rounded.toPlainString(), rounded);
        } catch (ArithmeticException | IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean isExprChar(char c) {
        return (c >= '0' && c <= '9')
                || c == '.' || c == '+' || c == '-' || c == '*' || c == '/'
                || c == '^' || c == '%' || c == '(' || c == ')' || c == ' ';
    }

    private static boolean containsMeaningfulOperator(String expr) {
        int ops = 0;
        for (int i = 0; i < expr.length(); i++) {
            char c = expr.charAt(i);
            if (c == '+' || c == '*' || c == '/' || c == '^' || c == '%') {
                ops++;
            } else if (c == '-' && i > 0) {
                char prev = expr.charAt(i - 1);
                if (Character.isDigit(prev) || prev == ')' || prev == '%') {
                    ops++;
                }
            }
        }
        return ops > 0;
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

        // expression := term (('+' | '-') term)*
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
                    // Binary modulo only if followed by a number or '('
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

        // power := unary ('^' unary)*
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

            // Check postfix '%' (only when NOT followed by another digit/'('/'.' which indicates binary modulo)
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
