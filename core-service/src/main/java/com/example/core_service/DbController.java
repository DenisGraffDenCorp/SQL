package com.example.core_service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import java.sql.Timestamp;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "*")
public class DbController {

    private final JdbcTemplate jdbc;

    public DbController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private void validateTableName(String table) {
        if (!table.matches("[a-zA-Z0-9_]+")) {
            throw new IllegalArgumentException("Invalid table name: " + table);
        }
    }

    // КОНВЕРТЕР ТИПОВ
    private Object convert(Object val) {
        if (val == null) return null;
        String s = String.valueOf(val).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) return null;

        if ("true".equalsIgnoreCase(s)) return true;
        if ("false".equalsIgnoreCase(s)) return false;

        if (s.matches("^\\d{4}-\\d{2}-\\d{2}.*")) {
            try {
                if (s.contains("+")) s = s.substring(0, s.indexOf("+"));
                if (s.endsWith("Z")) s = s.substring(0, s.length() - 1);
                s = s.replace("T", " ");
                if (s.length() == 10) s += " 00:00:00";
                return Timestamp.valueOf(s);
            } catch (Exception e) {
                return s;
            }
        }
        return s;
    }

    @GetMapping("/tables/{table}")
    public List<Map<String, Object>> getTable(@PathVariable String table) {
        validateTableName(table);
        return jdbc.queryForList("SELECT * FROM public." + table + " ORDER BY id");
    }

    @PostMapping("/tables/{table}")
    public void insertRow(@PathVariable String table, @RequestBody Map<String, Object> row) {
        validateTableName(table);
        Map<String, Object> cleanRow = new HashMap<>();
        for (String k : row.keySet()) {
            if (!"id".equals(k)) {
                cleanRow.put(k, convert(row.get(k)));
            }
        }
        if (cleanRow.isEmpty()) return;

        List<String> cols = new ArrayList<>(cleanRow.keySet());
        List<Object> vals = new ArrayList<>();
        List<String> ph = new ArrayList<>();
        for (String col : cols) {
            vals.add(cleanRow.get(col));
            ph.add("?");
        }

        String sql = "INSERT INTO public." + table + " (" + String.join(",", cols) + ") VALUES (" + String.join(",", ph) + ")";
        try {
            jdbc.update(sql, vals.toArray());
        } catch (Exception e) {
            e.printStackTrace();
            throw new RuntimeException("DB Error: " + e.getMessage());
        }
    }

    @PutMapping("/tables/{table}/{id}")
    public void updateRow(@PathVariable String table, @PathVariable String id, @RequestBody Map<String, Object> row) {
        validateTableName(table);
        Map<String, Object> cleanRow = new HashMap<>();
        for (String k : row.keySet()) {
            if (!"id".equals(k)) {
                Object val = convert(row.get(k));
                if (val != null) {
                    cleanRow.put(k, val);
                }
            }
        }

        if (cleanRow.isEmpty()) return;

        List<String> sets = new ArrayList<>();
        List<Object> vals = new ArrayList<>();
        for (String col : cleanRow.keySet()) {
            sets.add(col + "=?");
            vals.add(cleanRow.get(col));
        }

        Object safeId;
        try { safeId = Long.parseLong(id); } catch(Exception e) { safeId = id; }
        vals.add(safeId);

        String sql = "UPDATE public." + table + " SET " + String.join(",", sets) + " WHERE id=?";
        try {
            jdbc.update(sql, vals.toArray());
        } catch (Exception e) {
            e.printStackTrace();
            throw new RuntimeException("DB Error: " + e.getMessage());
        }
    }

    @DeleteMapping("/tables/{table}/{id}")
    public void deleteRow(@PathVariable String table, @PathVariable String id) {
        validateTableName(table);
        Object safeId;
        try { safeId = Long.parseLong(id); } catch(Exception e) { safeId = id; }
        jdbc.update("DELETE FROM public." + table + " WHERE id=?", safeId);
    }

    /* ==================== ОТЧЁТЫ ==================== */

    @GetMapping("/reports/{reportKey}")
    public List<Map<String, Object>> getReport(
            @PathVariable String reportKey,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) Integer limit) {

        try {
            return switch (reportKey) {
                case "sales-monthly" -> getSalesMonthly(from, to);
                case "top-clients" -> getTopClients(limit != null ? limit : 5);
                case "sold-cars" -> getSoldGoods(from, to);
                case "profit" -> getProfitReport(from, to);
                case "employees" -> getEmployees();
                default -> new ArrayList<>();
            };
        } catch (Exception e) {
            e.printStackTrace();
            throw new RuntimeException("Report error: " + e.getMessage());
        }
    }

    // КОНВЕРТЕР ДАТА ДД.МММ.ГГГГ -> ГГГГ-МММ-ДД
    private String convertDateFormat(String dateStr) {
        if (dateStr == null || dateStr.isEmpty()) {
            return dateStr;
        }

        String[] parts = dateStr.split("\\.");
        if (parts.length == 3) {
            // Входит: "10.01.2000"
            // Выходит: "2000-01-10"
            return parts[2] + "-" + parts[1] + "-" + parts[0];
        }
        return dateStr;
    }

    private List<Map<String, Object>> getSalesMonthly(String from, String to) {
        String sql = "SELECT * FROM orders WHERE 1=1";
        List<Object> params = new ArrayList<>();

        if (from != null && !from.isEmpty()) {
            String convertedFrom = convertDateFormat(from);
            // Используем каст ::date, чтобы PostgreSQL сам разобрал строку 'YYYY-MM-DD'
            sql += " AND DATE(created_at) >= ?::date";
            params.add(convertedFrom);
        }
        if (to != null && !to.isEmpty()) {
            String convertedTo = convertDateFormat(to);
            sql += " AND DATE(created_at) <= ?::date";
            params.add(convertedTo);
        }

        sql += " ORDER BY created_at DESC";

        if (params.isEmpty()) {
            return jdbc.queryForList(sql);
        } else {
            return jdbc.queryForList(sql, params.toArray());
        }
    }

    private List<Map<String, Object>> getTopClients(int limit) {
        String sql = "SELECT c.* FROM client c ORDER BY c.id DESC LIMIT ?";
        List<Object> params = new ArrayList<>();
        params.add(limit);
        return jdbc.queryForList(sql, params.toArray());
    }

    private List<Map<String, Object>> getSoldGoods(String from, String to) {
        String sql = "SELECT * FROM orders WHERE 1=1";
        List<Object> params = new ArrayList<>();

        if (from != null && !from.isEmpty()) {
            String convertedFrom = convertDateFormat(from);
            sql += " AND DATE(created_at) >= ?::date";
            params.add(convertedFrom);
        }
        if (to != null && !to.isEmpty()) {
            String convertedTo = convertDateFormat(to);
            sql += " AND DATE(created_at) <= ?::date";
            params.add(convertedTo);
        }

        sql += " ORDER BY created_at DESC";

        if (params.isEmpty()) {
            return jdbc.queryForList(sql);
        } else {
            return jdbc.queryForList(sql, params.toArray());
        }
    }

    private List<Map<String, Object>> getProfitReport(String from, String to) {
        String sql = "SELECT * FROM orders WHERE 1=1";
        List<Object> params = new ArrayList<>();

        if (from != null && !from.isEmpty()) {
            String convertedFrom = convertDateFormat(from);
            sql += " AND DATE(created_at) >= ?::date";
            params.add(convertedFrom);
        }
        if (to != null && !to.isEmpty()) {
            String convertedTo = convertDateFormat(to);
            sql += " AND DATE(created_at) <= ?::date";
            params.add(convertedTo);
        }

        sql += " ORDER BY created_at DESC";

        if (params.isEmpty()) {
            return jdbc.queryForList(sql);
        } else {
            return jdbc.queryForList(sql, params.toArray());
        }
    }

    private List<Map<String, Object>> getEmployees() {
        String sql = "SELECT * FROM sellers ORDER BY id";
        return jdbc.queryForList(sql);
    }
}
