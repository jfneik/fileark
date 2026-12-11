package com.fileark.core.rule;

import com.fileark.core.exception.ErrorCode;
import com.fileark.core.exception.FileArkException;
import com.fileark.core.model.FileMeta;

import java.time.Clock;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** 规则求值引擎（按 priority 升序短路匹配，条件为 AND） */
public final class RuleEngine {

    private static final int MAX_PATTERN_CACHE = 256;

    private final Clock clock;
    private final Map<String, Pattern> patternCache = new ConcurrentHashMap<>();

    public RuleEngine(Clock clock) {
        this.clock = clock;
    }

    public Optional<RuleAction> firstMatch(FileMeta file, List<Rule> rules) {
        if (file == null || rules == null || rules.isEmpty()) {
            return Optional.empty();
        }
        return rules.stream()
                .filter(r -> r != null && r.enabled() && r.action() != null)
                .sorted(Comparator.comparingInt(Rule::priority).thenComparingLong(Rule::id))
                .filter(r -> {
                    List<Condition> conds = r.conditions();
                    return conds != null && conds.stream().allMatch(c -> matches(c, file));
                })
                .map(Rule::action)
                .findFirst();
    }

    boolean matches(Condition c, FileMeta f) {
        if (c == null || c.field() == null || c.op() == null || c.value() == null) {
            return false;
        }
        return switch (c.field()) {
            case TYPE -> compare(c, f.category() == null ? "OTHER" : f.category().name());
            case SIZE_BYTES -> compare(c, Long.toString(f.size()));
            case AGE_DAYS -> compare(c, Long.toString(ageDays(f)));
            case NAME_REGEX_FIELD -> compare(c, f.path().getFileName() == null ? "" : f.path().getFileName().toString());
            case SRC_PREFIX -> matchPrefix(c, f.path().toString());
        };
    }

    private long ageDays(FileMeta f) {
        if (f.mtime() == null) {
            return 0L;
        }
        return Duration.between(f.mtime(), clock.instant()).toDays();
    }

    private boolean matchPrefix(Condition c, String actualPath) {
        String actual = actualPath.replace('\\', '/');
        String expected = c.value().replace('\\', '/');
        return switch (c.op()) {
            case EQ -> actual.startsWith(expected);
            case NEQ -> !actual.startsWith(expected);
            case MATCHES -> compile(c.value()).matcher(actualPath).find();
            case GT, GTE, LT, LTE -> compareNumeric(c.op(), actual, expected);
        };
    }

    private boolean compare(Condition c, String actual) {
        String expected = c.value();
        return switch (c.op()) {
            case EQ -> actual.equals(expected);
            case NEQ -> !actual.equals(expected);
            case MATCHES -> compile(expected).matcher(actual).find();
            case GT, GTE, LT, LTE -> compareNumeric(c.op(), actual, expected);
        };
    }

    private Pattern compile(String regex) {
        if (patternCache.size() >= MAX_PATTERN_CACHE) {
            patternCache.clear();
        }
        try {
            return patternCache.computeIfAbsent(regex, Pattern::compile);
        } catch (PatternSyntaxException e) {
            throw new FileArkException(ErrorCode.INVALID_REQUEST, "非法正则表达式: " + regex, e.getMessage(), e);
        }
    }

    private boolean compareNumeric(Operator op, String actual, String expected) {
        try {
            double a = Double.parseDouble(actual);
            double e = Double.parseDouble(expected);
            return switch (op) {
                case GT -> a > e;
                case GTE -> a >= e;
                case LT -> a < e;
                case LTE -> a <= e;
                default -> false;
            };
        } catch (NumberFormatException ex) {
            int cmp = actual.compareTo(expected);
            return switch (op) {
                case GT -> cmp > 0;
                case GTE -> cmp >= 0;
                case LT -> cmp < 0;
                case LTE -> cmp <= 0;
                default -> false;
            };
        }
    }
}
