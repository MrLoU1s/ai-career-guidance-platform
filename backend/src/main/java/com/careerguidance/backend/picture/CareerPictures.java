package com.careerguidance.backend.picture;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Every active career's picture (Decision 102, R-2), as the careers import loaded it into {@code career_records.picture}: the
 * career's value from 0 to 1 for each kind of work, in {@link WorkKinds}' order. Read from the database, which is the one run-time copy,
 * and kept until the loaded dataset version changes. A career whose picture is missing or unreadable is not here, so it is in no list
 * the scorer makes; the import refuses such a dataset, so that happens only with a copy that has no pictures at all.
 */
public class CareerPictures {

    private final JdbcTemplate jdbc;
    private final WorkKinds kinds;
    private volatile Snapshot snapshot;

    /** The pictures of one loaded dataset version. */
    private record Snapshot(String version, Map<String, double[]> pictures) {
    }

    public CareerPictures(JdbcTemplate jdbc, WorkKinds kinds) {
        this.jdbc = jdbc;
        this.kinds = kinds;
    }

    public WorkKinds kinds() {
        return kinds;
    }

    /** Every active career's picture by identifier, in identifier order. */
    public Map<String, double[]> all() {
        List<String> versions = jdbc.queryForList("SELECT DISTINCT dataset_version FROM career_records", String.class);
        String version = versions.size() == 1 ? versions.get(0) : null;
        Snapshot have = snapshot;
        if (have != null && version != null && version.equals(have.version())) {
            return have.pictures();
        }
        Map<String, double[]> pictures = new LinkedHashMap<>();
        jdbc.query("SELECT career_id, picture FROM career_records WHERE status = 'active' ORDER BY career_id", rs -> {
            double[] values = kinds.parse(rs.getString("picture"));
            if (values != null) {
                pictures.put(rs.getString("career_id"), values);
            }
        });
        Map<String, double[]> frozen = Collections.unmodifiableMap(pictures);
        snapshot = version == null ? null : new Snapshot(version, frozen);
        return frozen;
    }

    /** One active career's picture, or null. */
    public double[] of(String careerId) {
        return all().get(careerId);
    }
}
