package com.careerguidance.backend.account;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * A student's own copy of what is held about them (Decision 154; the Data Protection Act's right of access). It is built from the database's
 * own structure, not from a list of tables written here: every table that a student's data reaches through {@code ON DELETE CASCADE} from
 * {@code users} is exported, which is exactly the set FR-10's deletion removes and {@code PersonalDataSchemaTest} already guards. So a table
 * added for a later feature is in the copy the day it is added, and a test fails if it is not.
 *
 * <p>Left out, and why: a table that holds only hashes of one-time tokens ({@link #NOT_EXPORTED}), and in every table the columns that are
 * a hash, a token version or a vector of numbers computed from a student's words ({@link #isInternal}). The copy holds what the student
 * wrote or chose, what the platform made for them, and the token counts of the calls made for them; it never holds a password, a hash or
 * anyone else's data. The anonymous tables name nobody and are not in it.
 */
@Service
public class StudentDataExport {

    /** Tables reached from {@code users} that hold nothing but hashes of one-time tokens. */
    public static final Set<String> NOT_EXPORTED = Set.of("password_tokens");

    /** Tables that name a student with a link that is cut when the account goes (ON DELETE SET NULL): counts of calls, no text. */
    public static final Set<String> COUNTS_ONLY = Set.of("llm_usage", "web_search_usage");

    /** One table in the copy: its name and the statement that selects this student's rows as JSON, one per row. */
    record Part(String table, String sql) {
    }

    private record Edge(String child, String childColumn, String parent, String parentColumn) {
    }

    private static final String EDGES = "SELECT conrelid::regclass::text AS child, a.attname AS child_column, confrelid::regclass::text AS parent, "
            + "af.attname AS parent_column FROM pg_constraint c "
            + "JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = c.conkey[1] "
            + "JOIN pg_attribute af ON af.attrelid = c.confrelid AND af.attnum = c.confkey[1] "
            + "WHERE c.contype = 'f' AND c.confdeltype = 'c' AND cardinality(c.conkey) = 1 AND c.connamespace = 'public'::regnamespace";

    private static final Map<String, String> TITLES = Map.ofEntries(
            Map.entry("users", "Account"),
            Map.entry("student_profiles", "Profile"),
            Map.entry("conversations", "Conversations"),
            Map.entry("messages", "Messages in conversations"),
            Map.entry("conversation_summaries", "Summaries kept of conversations"),
            Map.entry("student_facts", "What the assistant remembers"),
            Map.entry("interest_checks", "Interest checks"),
            Map.entry("interest_results", "Interest check results"),
            Map.entry("interest_facets", "Interests kept from the check"),
            Map.entry("student_picture", "Your picture of the work you want"),
            Map.entry("recommendations", "Career recommendations"),
            Map.entry("recommendation_items", "Recommended careers"),
            Map.entry("record_entries", "Your record"),
            Map.entry("cv_versions", "CV versions"),
            Map.entry("coaching_runs", "CV coaching runs"),
            Map.entry("job_descriptions", "Saved job descriptions"),
            Map.entry("interview_sessions", "Interview practice sessions"),
            Map.entry("interview_turns", "Interview practice answers and feedback"),
            Map.entry("llm_usage", "Tokens used by calls made for you (counts only)"),
            Map.entry("web_search_usage", "Web searches made for you (counts only)"));

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;
    private volatile List<Part> plan;

    public StudentDataExport(JdbcTemplate jdbc, ObjectMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    /** The copy for one student, as a tree ready to be written as JSON. */
    @Transactional(readOnly = true)
    public JsonNode export(long userId) {
        Map<String, Object> copy = new LinkedHashMap<>();
        copy.put("about", "A copy of what TunzaCV holds about your account: what you wrote or chose, what the platform made for you, and "
                + "the size of the calls made on your behalf. It holds no password and nothing about anyone else. Each part is named "
                + "after the table it comes from.");
        copy.put("generatedAt", clock.instant().toString());
        List<Map<String, Object>> parts = new ArrayList<>();
        for (Part part : plan()) {
            List<JsonNode> rows = new ArrayList<>();
            Object[] parameters = java.util.Collections.nCopies((int) part.sql().chars().filter(c -> c == '?').count(), userId).toArray();
            for (String row : jdbc.queryForList(part.sql(), String.class, parameters)) {
                rows.add(json.readTree(row));
            }
            if (rows.isEmpty()) {
                continue;
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("table", part.table());
            entry.put("title", TITLES.getOrDefault(part.table(), part.table().replace('_', ' ')));
            entry.put("rows", rows);
            parts.add(entry);
        }
        copy.put("parts", parts);
        return json.valueToTree(copy);
    }

    /** The tables in the copy, found from the database's foreign keys; the schema test compares this with what deletion removes. */
    public List<String> tables() {
        return plan().stream().map(Part::table).toList();
    }

    synchronized List<Part> plan() {
        if (plan == null) {
            plan = build();
        }
        return plan;
    }

    private List<Part> build() {
        List<Edge> edges = jdbc.query(EDGES, (rs, row) -> new Edge(rs.getString("child"), rs.getString("child_column"),
                rs.getString("parent"), rs.getString("parent_column")));
        // breadth first from users: a table's depth is the fewest links from a student's own row
        Map<String, Integer> depth = new LinkedHashMap<>();
        depth.put("users", 0);
        boolean grew = true;
        while (grew) {
            grew = false;
            for (Edge edge : edges) {
                if (depth.containsKey(edge.parent()) && !depth.containsKey(edge.child())) {
                    depth.put(edge.child(), depth.get(edge.parent()) + 1);
                    grew = true;
                }
            }
        }
        List<Part> parts = new ArrayList<>();
        for (String table : depth.keySet()) {
            if (NOT_EXPORTED.contains(table)) {
                continue;
            }
            String filter = table.equals("users") ? "@.user_id = ?" : filterFor(table, depth, edges, 0);
            parts.add(new Part(table, "SELECT (to_jsonb(t)" + removals(table) + ")::text FROM " + table + " t WHERE "
                    + filter.replace("@.", "t.") + " ORDER BY 1"));
        }
        for (String table : COUNTS_ONLY) {
            parts.add(new Part(table, "SELECT (to_jsonb(t)" + removals(table) + ")::text FROM " + table + " t WHERE t.user_id = ? ORDER BY 1"));
        }
        return List.copyOf(parts);
    }

    /**
     * The condition that picks a table's rows for one student, written with {@code @} for the table's own alias: any of its cascading links
     * to a table nearer to {@code users} whose own rows are the student's. Each link brings one parameter, so the caller binds the same
     * student once for every {@code ?} in the statement.
     */
    private String filterFor(String table, Map<String, Integer> depth, List<Edge> edges, int level) {
        List<String> alternatives = new ArrayList<>();
        for (Edge edge : edges) {
            if (!edge.child().equals(table) || !depth.containsKey(edge.parent())
                    || depth.get(edge.parent()) >= depth.get(table)) {
                continue;
            }
            if (edge.parent().equals("users")) {
                alternatives.add("@." + edge.childColumn() + " = ?");
            }
            else {
                String alias = "p" + level;
                String parentFilter = filterFor(edge.parent(), depth, edges, level + 1).replace("@.", alias + ".");
                alternatives.add("@." + edge.childColumn() + " IN (SELECT " + alias + "." + edge.parentColumn() + " FROM " + edge.parent()
                        + " " + alias + " WHERE " + parentFilter + ")");
            }
        }
        if (alternatives.isEmpty()) {
            throw new IllegalStateException("No path from users to " + table);
        }
        return String.join(" OR ", alternatives);
    }

    /** {@code - 'column'} for each column that must not leave the server in a copy. */
    private String removals(String table) {
        Set<String> internal = new LinkedHashSet<>();
        jdbc.query("SELECT column_name, data_type, udt_name FROM information_schema.columns WHERE table_schema = 'public' AND table_name = ?",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                    if (isInternal(rs.getString("column_name"), rs.getString("udt_name"))) {
                        internal.add(rs.getString("column_name"));
                    }
                }, table);
        StringBuilder out = new StringBuilder();
        for (String column : internal) {
            out.append(" - '").append(column.replace("'", "''")).append("'");
        }
        return out.toString();
    }

    /** A hash, a token version, or a vector computed from a student's words: kept by the platform for its own use, not the student's data. */
    static boolean isInternal(String column, String type) {
        String name = column.toLowerCase();
        return name.contains("hash") || name.contains("embedding") || name.equals("token_version") || "vector".equals(type);
    }
}
