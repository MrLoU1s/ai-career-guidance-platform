package com.careerguidance.backend.account;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.careerguidance.backend.datasets.DatasetImportService;
import com.careerguidance.backend.datasets.DatasetStatus;
import com.careerguidance.backend.llm.LlmProperties;
import com.careerguidance.backend.user.User;

/**
 * What the administrator sees of how the platform is doing (Decision 154): the numbers for today, the record of what administrators did,
 * what students needed that the platform did not have, and how many tokens each account used. All of it is read-only and all of it is
 * counts: nothing here returns anything a student wrote, and an address appears only beside a count.
 */
@Service
public class AdminConsoleService {

    /** What the usage page may be sorted and filtered by; anything else is ignored, so no request can put its own text in the query. */
    static final Set<String> SORTS = Set.of("today", "range", "calls", "email", "created");
    static final Set<String> FILTERS = Set.of("all", "used", "half", "new", "deactivated");

    public record Accounts(long total, long students, long newToday, long newLast7Days, long pendingDeletion, long deactivated,
            long waitingForPassword) {
    }

    public record Tokens(long usedToday, long dailyBudget, long perStudentBudget, long callsToday) {
    }

    public record Emails(int sentLastDay, int limit) {
    }

    public record SignUp(boolean open, boolean setHere) {
    }

    public record Versions(String knowledgeBase, String careers, int consent) {
    }

    /** One day of the trend the overview draws: tokens the model's calls used and student accounts made, oldest day first. */
    public record TrendDay(LocalDate day, long tokens, long newAccounts) {
    }

    public record Overview(Accounts accounts, Tokens tokens, Emails emails, SignUp signUp, Versions versions, List<TrendDay> trend) {
    }

    public record ActionRow(long id, Instant at, long adminId, String action, Long targetId, Integer count, String reason,
            String outcome) {
    }

    public record ActionPage(List<ActionRow> actions, long matching, int page, int pageSize) {
    }

    public record GapRow(String kind, String topic, long total, long daysSeen, LocalDate lastSeen) {
    }

    public record Gaps(int days, List<GapRow> rows, Map<String, Long> totals) {
    }

    public record UsageRow(long userId, String email, boolean active, boolean isNew, long today, long inRange, long calls,
            Map<String, Long> byUse) {
    }

    public record UsagePage(List<UsageRow> rows, long matching, int page, int pageSize, int days, long platformToday,
            long perStudentBudget, long withoutAnAccount) {
    }

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final AccountProperties accountProperties;
    private final AccountCodes codes;
    private final AdminSettings settings;
    private final LlmProperties llm;
    private final DatasetImportService datasets;

    public AdminConsoleService(JdbcTemplate jdbc, Clock clock, AccountProperties accountProperties, AccountCodes codes,
            AdminSettings settings, LlmProperties llm, DatasetImportService datasets) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.accountProperties = accountProperties;
        this.codes = codes;
        this.settings = settings;
        this.llm = llm;
        this.datasets = datasets;
    }

    @Transactional(readOnly = true)
    public Overview overview() {
        Instant now = clock.instant();
        Instant startOfToday = LocalDate.now(clock).atStartOfDay(clock.getZone()).toInstant();
        Instant weekAgo = now.minus(java.time.Duration.ofDays(7));
        LocalDate today = LocalDate.now(clock);

        Accounts accounts = new Accounts(
                count("SELECT count(*) FROM users"),
                count("SELECT count(*) FROM users WHERE role = 'STUDENT'"),
                count("SELECT count(*) FROM users WHERE role = 'STUDENT' AND created_at >= ?", java.sql.Timestamp.from(startOfToday)),
                count("SELECT count(*) FROM users WHERE role = 'STUDENT' AND created_at >= ?", java.sql.Timestamp.from(weekAgo)),
                count("SELECT count(*) FROM users WHERE role = 'STUDENT' AND deletion_due_at IS NOT NULL"),
                count("SELECT count(*) FROM users WHERE role = 'STUDENT' AND NOT active AND deletion_due_at IS NULL"),
                count("SELECT count(*) FROM users WHERE role = 'STUDENT' AND active AND password_hash IS NULL AND deletion_due_at IS NULL"));
        Tokens tokens = new Tokens(
                count("SELECT COALESCE(SUM(tokens_in + tokens_out), 0) FROM llm_usage WHERE day = ?", today),
                llm.budget().globalDailyTokens(), llm.budget().perStudentDailyTokens(),
                count("SELECT count(*) FROM llm_usage WHERE day = ?", today));
        Emails emails = new Emails(codes.sentInLastDay(now), accountProperties.messagesPerDay());
        DatasetStatus status = datasets.status();
        Versions versions = new Versions(status.knowledgeBase() == null ? null : status.knowledgeBase().loadedVersion(),
                status.careers() == null ? null : status.careers().loadedVersion(), User.CONSENT_VERSION);
        return new Overview(accounts, tokens, emails, new SignUp(settings.signUpOpen(), settings.signUpSetHere()), versions, trend(today));
    }

    /** The last seven days, today last, with a zero for a day with nothing: what the overview draws as bars. Counts only. */
    private List<TrendDay> trend(LocalDate today) {
        LocalDate from = today.minusDays(6);
        Map<LocalDate, Long> tokens = new LinkedHashMap<>();
        jdbc.query("SELECT day, SUM(tokens_in + tokens_out) AS total FROM llm_usage WHERE day >= ? AND day <= ? GROUP BY day",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> tokens.put(rs.getDate("day").toLocalDate(), rs.getLong("total")),
                java.sql.Date.valueOf(from), java.sql.Date.valueOf(today));
        Map<LocalDate, Long> made = new LinkedHashMap<>();
        jdbc.query("SELECT (created_at AT TIME ZONE ?)::date AS day, count(*) AS total FROM users WHERE role = 'STUDENT' AND created_at >= ? "
                + "GROUP BY 1", (org.springframework.jdbc.core.RowCallbackHandler) rs -> made.put(rs.getDate("day").toLocalDate(), rs.getLong("total")),
                clock.getZone().getId(), java.sql.Timestamp.from(from.atStartOfDay(clock.getZone()).toInstant()));
        List<TrendDay> days = new ArrayList<>();
        for (LocalDate day = from; !day.isAfter(today); day = day.plusDays(1)) {
            days.add(new TrendDay(day, tokens.getOrDefault(day, 0L), made.getOrDefault(day, 0L)));
        }
        return days;
    }

    @Transactional(readOnly = true)
    public ActionPage actions(String action, int page, int size) {
        int pageSize = size < 1 ? 50 : Math.min(size, 100);
        int pageNumber = Math.max(page, 0);
        boolean filtered = action != null && !action.isBlank();
        String where = filtered ? " WHERE action = ?" : "";
        List<Object> arguments = new ArrayList<>();
        if (filtered) {
            arguments.add(action.strip().toUpperCase());
        }
        long matching = count("SELECT count(*) FROM admin_actions" + where, arguments.toArray());
        arguments.add(pageSize);
        arguments.add((long) pageNumber * pageSize);
        List<ActionRow> rows = jdbc.query("SELECT id, created_at, admin_id, action, target_id, count, reason, outcome FROM admin_actions"
                + where + " ORDER BY id DESC LIMIT ? OFFSET ?", AdminConsoleService::actionRow, arguments.toArray());
        return new ActionPage(rows, matching, pageNumber, pageSize);
    }

    @Transactional(readOnly = true)
    public Gaps gaps(int days) {
        int span = Math.min(Math.max(days, 1), 365);
        LocalDate from = LocalDate.now(clock).minusDays(span - 1L);
        List<GapRow> rows = jdbc.query("SELECT kind, topic, SUM(count) AS total, COUNT(DISTINCT day) AS days_seen, MAX(day) AS last_seen "
                + "FROM gap_log WHERE day >= ? GROUP BY kind, topic ORDER BY total DESC, kind, topic LIMIT 300",
                (rs, row) -> new GapRow(rs.getString("kind"), rs.getString("topic"), rs.getLong("total"), rs.getLong("days_seen"),
                        rs.getDate("last_seen").toLocalDate()), from);
        Map<String, Long> totals = new LinkedHashMap<>();
        jdbc.query("SELECT kind, SUM(count) AS total FROM gap_log WHERE day >= ? GROUP BY kind ORDER BY kind",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> totals.put(rs.getString("kind"), rs.getLong("total")), from);
        return new Gaps(span, rows, totals);
    }

    @Transactional(readOnly = true)
    public UsagePage usage(int days, String use, String filter, String query, String sort, boolean ascending, int page, int size) {
        int span = Math.min(Math.max(days, 1), 90);
        int pageSize = size < 1 ? 50 : Math.min(size, 100);
        int pageNumber = Math.max(page, 0);
        LocalDate today = LocalDate.now(clock);
        LocalDate from = today.minusDays(span - 1L);
        String wantedFilter = FILTERS.contains(filter) ? filter : "all";
        String wantedSort = SORTS.contains(sort) ? sort : "today";
        String column = switch (wantedSort) {
            case "range" -> "in_range";
            case "calls" -> "calls";
            case "email" -> "email";
            case "created" -> "created_at";
            default -> "today";
        };
        boolean byUse = use != null && !use.isBlank();
        String needle = query == null ? "" : query.strip().toLowerCase();

        List<Object> inner = new ArrayList<>();
        inner.add(java.sql.Date.valueOf(today));
        inner.add(java.sql.Date.valueOf(from));
        inner.add(java.sql.Date.valueOf(today));
        StringBuilder join = new StringBuilder("LEFT JOIN llm_usage l ON l.user_id = u.user_id AND l.day >= ? AND l.day <= ?");
        if (byUse) {
            join.append(" AND l.use = ?");
            inner.add(use.strip().toLowerCase());
        }
        StringBuilder where = new StringBuilder("u.role = 'STUDENT' AND u.deletion_due_at IS NULL");
        if (!needle.isEmpty()) {
            where.append(" AND u.email LIKE ? ESCAPE '\\'");
            inner.add("%" + needle.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
        }
        // parameters are in textual order: SELECT's today, the join's two days, its use, then the WHERE's address
        String cte = "WITH agg AS (SELECT u.user_id, u.email, u.active, u.created_at, "
                + "COALESCE(SUM(CASE WHEN l.day = ? THEN l.tokens_in + l.tokens_out END), 0) AS today, "
                + "COALESCE(SUM(l.tokens_in + l.tokens_out), 0) AS in_range, COUNT(l.llm_usage_id) AS calls "
                + "FROM users u " + join + " WHERE " + where
                + " GROUP BY u.user_id, u.email, u.active, u.created_at) ";

        List<Object> outer = new ArrayList<>(inner);
        String filterSql = switch (wantedFilter) {
            case "used" -> " WHERE in_range > 0";
            case "half" -> {
                outer.add(llm.budget().perStudentDailyTokens() / 2);
                yield " WHERE today >= ?";
            }
            case "new" -> {
                outer.add(java.sql.Timestamp.from(clock.instant().minus(java.time.Duration.ofDays(7))));
                yield " WHERE created_at >= ?";
            }
            case "deactivated" -> " WHERE NOT active";
            default -> "";
        };
        long matching = count(cte + "SELECT count(*) FROM agg" + filterSql, outer.toArray());
        List<Object> pageArguments = new ArrayList<>(outer);
        pageArguments.add(pageSize);
        pageArguments.add((long) pageNumber * pageSize);
        List<UsageRow> rows = jdbc.query(cte + "SELECT * FROM agg" + filterSql + " ORDER BY " + column
                + (ascending ? " ASC" : " DESC") + ", user_id DESC LIMIT ? OFFSET ?", (rs, row) -> usageRow(rs), pageArguments.toArray());

        if (!rows.isEmpty()) {
            Map<Long, Map<String, Long>> breakdown = new LinkedHashMap<>();
            StringBuilder marks = new StringBuilder();
            List<Object> ids = new ArrayList<>();
            ids.add(java.sql.Date.valueOf(from));
            ids.add(java.sql.Date.valueOf(today));
            for (UsageRow row : rows) {
                marks.append(marks.isEmpty() ? "?" : ", ?");
                ids.add(row.userId());
            }
            jdbc.query("SELECT user_id, use, SUM(tokens_in + tokens_out) AS tokens FROM llm_usage WHERE day >= ? AND day <= ? "
                    + "AND user_id IN (" + marks + ") GROUP BY user_id, use",
                    (org.springframework.jdbc.core.RowCallbackHandler) rs -> breakdown
                            .computeIfAbsent(rs.getLong("user_id"), key -> new LinkedHashMap<>())
                            .put(rs.getString("use"), rs.getLong("tokens")), ids.toArray());
            rows = rows.stream().map(row -> new UsageRow(row.userId(), row.email(), row.active(), row.isNew(), row.today(),
                    row.inRange(), row.calls(), breakdown.getOrDefault(row.userId(), Map.of()))).toList();
        }
        long platformToday = count("SELECT COALESCE(SUM(tokens_in + tokens_out), 0) FROM llm_usage WHERE day = ?", java.sql.Date.valueOf(today));
        long withoutAccount = count("SELECT COALESCE(SUM(tokens_in + tokens_out), 0) FROM llm_usage WHERE user_id IS NULL "
                + "AND day >= ? AND day <= ?", java.sql.Date.valueOf(from), java.sql.Date.valueOf(today));
        return new UsagePage(rows, matching, pageNumber, pageSize, span, platformToday, llm.budget().perStudentDailyTokens(),
                withoutAccount);
    }

    private long count(String sql, Object... arguments) {
        Long value = jdbc.queryForObject(sql, Long.class, arguments);
        return value == null ? 0 : value;
    }

    private static ActionRow actionRow(ResultSet rs, int row) throws SQLException {
        int targetId = rs.getInt("target_id");
        Long target = rs.wasNull() ? null : (long) targetId;
        int count = rs.getInt("count");
        Integer counted = rs.wasNull() ? null : count;
        return new ActionRow(rs.getLong("id"), rs.getTimestamp("created_at").toInstant(), rs.getLong("admin_id"), rs.getString("action"),
                target, counted, rs.getString("reason"), rs.getString("outcome"));
    }

    private UsageRow usageRow(ResultSet rs) throws SQLException {
        java.sql.Timestamp created = rs.getTimestamp("created_at");
        boolean isNew = created != null && created.toInstant().isAfter(clock.instant().minus(java.time.Duration.ofDays(7)));
        return new UsageRow(rs.getLong("user_id"), rs.getString("email"), rs.getBoolean("active"), isNew, rs.getLong("today"),
                rs.getLong("in_range"), rs.getLong("calls"), Map.of());
    }
}
