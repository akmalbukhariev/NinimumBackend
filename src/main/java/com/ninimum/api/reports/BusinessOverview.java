package com.ninimum.api.reports;

import com.ninimum.api.admin.access.StaffAccess;
import com.ninimum.api.warehouse.WarehouseException;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * "Hisobot" overview (owner request 2026-11-27): one page with the whole business for a period —
 * money (sales, cost, expenses, losses, profit) with a day/week/month/year series, customers and staff
 * (active / inactive), and every employee's tasks (assigned, completed, pending) with the money tied to them.
 * Dates are Tashkent calendar days; times are stored in UTC (+5 h). Profit follows the Pul page rule:
 * delivered sales − cost of goods − expenses − write-offs and count shortages (other income is shown apart).
 * Each part needs its own permission: money → money.view, customers → customers.view,
 * employees → orders.view / delivery.view / warehouse.view. A part the user may not see is left out.
 */
@Service
public class BusinessOverview {
    static final String CANCELLED_AT = ReportsService.CANCELLED_AT;
    private final JdbcTemplate jdbc;
    public BusinessOverview(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional(readOnly = true)
    public Map<String,Object> run(Map<String,String> f) {
        boolean money = StaffAccess.can(StaffAccess.MONEY);
        boolean customers = StaffAccess.can("customers.view");
        boolean staff = StaffAccess.can("orders.view") || StaffAccess.can("delivery.view") || StaffAccess.can("warehouse.view");
        if (!money && !customers && !staff) throw new AccessDeniedException("ADMIN_PERMISSION_DENIED");

        LocalDate today = LocalDate.now(ReportsService.TASHKENT);
        LocalDate from = date(f.get("from"), today.withDayOfMonth(1)), to = date(f.get("to"), today);
        if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) > 3 * 366) throw new WarehouseException("WAREHOUSE_INVALID_INPUT");
        String group = switch (String.valueOf(f.get("group"))) { case "week", "month", "year" -> f.get("group"); default -> "day"; };
        if ("day".equals(group) && ChronoUnit.DAYS.between(from, to) > 400) group = "month";

        var out = new LinkedHashMap<String,Object>();
        out.put("from", from.toString()); out.put("to", to.toString()); out.put("group", group);
        out.put("can_money", money); out.put("can_customers", customers); out.put("can_staff", staff);

        // The same-length period just before, to show the change.
        long days = ChronoUnit.DAYS.between(from, to) + 1;
        LocalDate prevTo = from.minusDays(1), prevFrom = prevTo.minusDays(days - 1);
        out.put("previous_from", prevFrom.toString()); out.put("previous_to", prevTo.toString());

        out.put("totals", totals(from, to, money));
        out.put("previous", totals(prevFrom, prevTo, money));
        out.put("series", series(from, to, group, money));
        if (money) out.put("expenses_by_type", safeList("SELECT COALESCE(e.name,'—') name,SUM(d.amount) amount,COUNT(*) documents FROM finance_documents d LEFT JOIN expense_types e ON e.id=d.expense_type_id " +
                "WHERE d.kind='EXPENSE' AND d.status='POSTED' AND d.doc_date BETWEEN ? AND ? GROUP BY e.name ORDER BY amount DESC", from, to));
        if (money) out.put("income_by_source", incomeBySource(from, to));
        if (customers || staff) out.put("users", users(from, to, customers, staff));
        if (staff) out.put("employees", employees(from, to, money));
        return out;
    }

    // ---- totals -------------------------------------------------------------------------------------------

    private Map<String,Object> totals(LocalDate from, LocalDate to, boolean money) {
        Object a = utc(from), b = utc(to.plusDays(1));
        var t = new LinkedHashMap<String,Object>();
        t.put("orders", count("SELECT COUNT(*) FROM orders WHERE ordered_at>=? AND ordered_at<?", a, b));
        t.put("paid_orders", count("SELECT COUNT(*) FROM orders WHERE payment_status='PAID' AND ordered_at>=? AND ordered_at<?", a, b));
        t.put("delivered", count("SELECT COUNT(*) FROM orders WHERE status='DELIVERED' AND delivered_at>=? AND delivered_at<?", a, b));
        t.put("cancelled", count("SELECT COUNT(*) FROM orders o WHERE status='CANCELLED' AND " + CANCELLED_AT + ">=? AND " + CANCELLED_AT + "<?", a, b));
        t.put("new_customers", count("SELECT COUNT(*) FROM users WHERE created_at>=? AND created_at<? AND phone_number NOT LIKE 'merged-%' AND phone_number NOT LIKE 'deleted-%'", a, b));
        t.put("buyers", count("SELECT COUNT(DISTINCT user_id) FROM orders WHERE payment_status='PAID' AND ordered_at>=? AND ordered_at<?", a, b));
        if (!money) return t;
        BigDecimal sales = dec("SELECT COALESCE(SUM(GREATEST(0,o.total_price-COALESCE((SELECT pr.refund_amount FROM delivery_partial_returns pr WHERE pr.order_id=o.id),0))),0) FROM orders o WHERE o.status='DELIVERED' AND o.delivered_at>=? AND o.delivered_at<?", a, b);
        BigDecimal cost = dec("SELECT COALESCE(SUM((i.quantity-" + RETURNED + ")*COALESCE(i.unit_cost_snapshot,p.cost_price)),0) FROM order_items i JOIN orders o ON o.id=i.order_id LEFT JOIN products p ON p.id=i.product_id WHERE o.status='DELIVERED' AND o.delivered_at>=? AND o.delivered_at<?", a, b);
        BigDecimal expenses = dec("SELECT COALESCE(SUM(amount),0) FROM finance_documents WHERE kind='EXPENSE' AND status='POSTED' AND doc_date BETWEEN ? AND ?", from, to);
        BigDecimal income = dec("SELECT COALESCE(SUM(amount),0) FROM finance_documents WHERE kind='INCOME' AND status='POSTED' AND doc_date BETWEEN ? AND ?", from, to);
        BigDecimal losses = dec("SELECT COALESCE(SUM(CASE WHEN kind='WRITEOFF' THEN cost_total END),0)+COALESCE(-SUM(CASE WHEN kind='COUNT' AND cost_total<0 THEN cost_total END),0) FROM inventory_documents WHERE status='POSTED' AND approved_at>=? AND approved_at<?", a, b);
        BigDecimal profit = sales.subtract(cost).subtract(expenses).subtract(losses);
        t.put("sales", sales); t.put("cost", cost); t.put("gross_profit", sales.subtract(cost)); t.put("expenses", expenses);
        t.put("other_income", income); t.put("losses", losses); t.put("profit", profit);
        t.put("margin_percent", sales.signum() == 0 ? null : profit.multiply(BigDecimal.valueOf(100)).divide(sales, 1, RoundingMode.HALF_UP));
        long delivered = ((Number) t.get("delivered")).longValue();
        t.put("average_order", delivered == 0 ? null : sales.divide(BigDecimal.valueOf(delivered), 0, RoundingMode.HALF_UP));
        return t;
    }

    static final String RETURNED = "COALESCE((SELECT SUM(ri.quantity) FROM delivery_partial_return_items ri WHERE ri.order_id=i.order_id AND ri.product_id=i.product_id),0)";

    // ---- series -------------------------------------------------------------------------------------------

    /** One row per day / week (Monday) / month / year in the period, empty periods included. */
    private List<Map<String,Object>> series(LocalDate from, LocalDate to, String group, boolean money) {
        var rows = new TreeMap<String, Map<String,Object>>();
        for (LocalDate d = bucketStart(from, group); !d.isAfter(to); d = next(d, group)) {
            var row = new LinkedHashMap<String,Object>(); row.put("period", d.toString());
            for (String k : List.of("orders", "delivered", "cancelled", "new_customers")) row.put(k, 0L);
            if (money) for (String k : List.of("sales", "cost", "expenses", "other_income", "losses", "profit")) row.put(k, BigDecimal.ZERO);
            rows.put(d.toString(), row);
        }
        Object a = utc(from), b = utc(to.plusDays(1));
        String utcDay = "DATE(DATE_ADD(%s,INTERVAL 5 HOUR))";
        merge(rows, "orders", "SELECT " + bucket(String.format(utcDay, "ordered_at"), group) + " k,COUNT(*) v FROM orders WHERE ordered_at>=? AND ordered_at<? GROUP BY k", a, b);
        merge(rows, "delivered", "SELECT " + bucket(String.format(utcDay, "delivered_at"), group) + " k,COUNT(*) v FROM orders WHERE status='DELIVERED' AND delivered_at>=? AND delivered_at<? GROUP BY k", a, b);
        merge(rows, "cancelled", "SELECT " + bucket(String.format(utcDay, CANCELLED_AT), group) + " k,COUNT(*) v FROM orders o WHERE status='CANCELLED' AND " + CANCELLED_AT + ">=? AND " + CANCELLED_AT + "<? GROUP BY k", a, b);
        merge(rows, "new_customers", "SELECT " + bucket(String.format(utcDay, "created_at"), group) + " k,COUNT(*) v FROM users WHERE created_at>=? AND created_at<? AND phone_number NOT LIKE 'merged-%' AND phone_number NOT LIKE 'deleted-%' GROUP BY k", a, b);
        if (money) {
            merge(rows, "sales", "SELECT " + bucket(String.format(utcDay, "o.delivered_at"), group) + " k,SUM(GREATEST(0,o.total_price-COALESCE((SELECT pr.refund_amount FROM delivery_partial_returns pr WHERE pr.order_id=o.id),0))) v FROM orders o WHERE o.status='DELIVERED' AND o.delivered_at>=? AND o.delivered_at<? GROUP BY k", a, b);
            merge(rows, "cost", "SELECT " + bucket(String.format(utcDay, "o.delivered_at"), group) + " k,SUM((i.quantity-" + RETURNED + ")*COALESCE(i.unit_cost_snapshot,p.cost_price)) v FROM order_items i JOIN orders o ON o.id=i.order_id LEFT JOIN products p ON p.id=i.product_id WHERE o.status='DELIVERED' AND o.delivered_at>=? AND o.delivered_at<? GROUP BY k", a, b);
            merge(rows, "expenses", "SELECT " + bucket("doc_date", group) + " k,SUM(amount) v FROM finance_documents WHERE kind='EXPENSE' AND status='POSTED' AND doc_date BETWEEN ? AND ? GROUP BY k", from, to);
            merge(rows, "other_income", "SELECT " + bucket("doc_date", group) + " k,SUM(amount) v FROM finance_documents WHERE kind='INCOME' AND status='POSTED' AND doc_date BETWEEN ? AND ? GROUP BY k", from, to);
            merge(rows, "losses", "SELECT " + bucket(String.format(utcDay, "approved_at"), group) + " k,SUM(CASE WHEN kind='WRITEOFF' THEN cost_total WHEN kind='COUNT' AND cost_total<0 THEN -cost_total ELSE 0 END) v FROM inventory_documents WHERE status='POSTED' AND approved_at>=? AND approved_at<? GROUP BY k", a, b);
            for (var row : rows.values()) row.put("profit", ((BigDecimal) row.get("sales")).subtract((BigDecimal) row.get("cost")).subtract((BigDecimal) row.get("expenses")).subtract((BigDecimal) row.get("losses")));
        }
        return new ArrayList<>(rows.values());
    }

    static String bucket(String day, String group) {
        String start = switch (group) {
            case "week" -> "DATE_SUB(" + day + ",INTERVAL WEEKDAY(" + day + ") DAY)";
            case "month" -> "DATE_FORMAT(" + day + ",'%Y-%m-01')";
            case "year" -> "DATE_FORMAT(" + day + ",'%Y-01-01')";
            default -> day;
        };
        return "DATE_FORMAT(" + start + ",'%Y-%m-%d')";
    }
    static LocalDate bucketStart(LocalDate d, String group) {
        return switch (group) { case "week" -> d.minusDays(d.getDayOfWeek().getValue() - 1); case "month" -> d.withDayOfMonth(1); case "year" -> d.withDayOfYear(1); default -> d; };
    }
    static LocalDate next(LocalDate d, String group) {
        return switch (group) { case "week" -> d.plusWeeks(1); case "month" -> d.plusMonths(1); case "year" -> d.plusYears(1); default -> d.plusDays(1); };
    }
    private void merge(TreeMap<String, Map<String,Object>> rows, String key, String sql, Object... args) {
        for (var r : safeList(sql, args)) {
            var row = rows.get(String.valueOf(r.get("k")));
            if (row == null || r.get("v") == null) continue;
            row.put(key, row.get(key) instanceof BigDecimal ? new BigDecimal(String.valueOf(r.get("v"))) : ((Number) r.get("v")).longValue());
        }
    }

    // ---- income sources -----------------------------------------------------------------------------------

    private List<Map<String,Object>> incomeBySource(LocalDate from, LocalDate to) {
        var list = new ArrayList<Map<String,Object>>();
        Object a = utc(from), b = utc(to.plusDays(1));
        var sales = new LinkedHashMap<String,Object>(); sales.put("name", "SALES");
        sales.put("amount", dec("SELECT COALESCE(SUM(GREATEST(0,o.total_price-COALESCE((SELECT pr.refund_amount FROM delivery_partial_returns pr WHERE pr.order_id=o.id),0))),0) FROM orders o WHERE o.status='DELIVERED' AND o.delivered_at>=? AND o.delivered_at<?", a, b));
        sales.put("documents", count("SELECT COUNT(*) FROM orders WHERE status='DELIVERED' AND delivered_at>=? AND delivered_at<?", a, b));
        list.add(sales);
        list.addAll(safeList("SELECT COALESCE(NULLIF(TRIM(counterparty),''),'—') name,SUM(amount) amount,COUNT(*) documents FROM finance_documents WHERE kind='INCOME' AND status='POSTED' AND doc_date BETWEEN ? AND ? GROUP BY 1 ORDER BY amount DESC", from, to));
        return list;
    }

    // ---- users --------------------------------------------------------------------------------------------

    private Map<String,Object> users(LocalDate from, LocalDate to, boolean customers, boolean staff) {
        var u = new LinkedHashMap<String,Object>();
        if (customers) {
            String real = " AND phone_number NOT LIKE 'merged-%'";
            u.put("customers_active", count("SELECT COUNT(*) FROM users WHERE status='ACTIVE' AND COALESCE(is_active,1)=1" + real));
            u.put("customers_inactive", count("SELECT COUNT(*) FROM users WHERE (status='BANNED' OR (status='ACTIVE' AND is_active=0))" + real));
            u.put("customers_deleted", count("SELECT COUNT(*) FROM users WHERE status='DELETED'" + real));
            // Bought something in the last 30 days (Tashkent), whatever period is chosen.
            u.put("customers_buying_30d", count("SELECT COUNT(DISTINCT user_id) FROM orders WHERE payment_status='PAID' AND ordered_at>=?", utc(LocalDate.now(ReportsService.TASHKENT).minusDays(29))));
        }
        if (staff) {
            u.put("couriers_active", count("SELECT COUNT(*) FROM delivery_app_workers WHERE status='ACTIVE'"));
            u.put("couriers_inactive", count("SELECT COUNT(*) FROM delivery_app_workers WHERE status<>'ACTIVE'"));
            u.put("couriers_online", count("SELECT COUNT(*) FROM delivery_app_workers WHERE status='ACTIVE' AND is_online=1"));
            u.put("warehouse_active", count("SELECT COUNT(*) FROM warehouse_workers WHERE status='ACTIVE'"));
            u.put("warehouse_inactive", count("SELECT COUNT(*) FROM warehouse_workers WHERE status<>'ACTIVE'"));
            u.put("admins_active", count("SELECT COUNT(*) FROM admin_users WHERE status='ACTIVE'"));
            u.put("admins_inactive", count("SELECT COUNT(*) FROM admin_users WHERE status<>'ACTIVE'"));
        }
        return u;
    }

    // ---- employees ----------------------------------------------------------------------------------------

    /**
     * One row per employee. Tasks: courier = deliveries (taken / delivered / failed / still carrying);
     * warehouse worker = orders to pack (started / packed / still open); admin staff = stock documents they made
     * (receipts and inventory documents: made / confirmed / still draft). Money: courier and warehouse worker =
     * value of the orders they delivered / packed; admin staff = income and expense documents they entered.
     */
    private List<Map<String,Object>> employees(LocalDate from, LocalDate to, boolean money) {
        Object a = utc(from), b = utc(to.plusDays(1));
        var list = new ArrayList<Map<String,Object>>();
        for (var w : safeList("SELECT w.id,w.worker_code code,w.full_name name,w.status," +
                "(SELECT COUNT(*) FROM delivery_jobs j WHERE j.delivery_worker_id=w.id AND COALESCE(j.accepted_at,j.created_at)>=? AND COALESCE(j.accepted_at,j.created_at)<?) assigned," +
                "(SELECT COUNT(*) FROM delivery_jobs j WHERE j.delivery_worker_id=w.id AND j.status='DELIVERED' AND j.delivered_at>=? AND j.delivered_at<?) completed," +
                "(SELECT COUNT(*) FROM delivery_jobs j WHERE j.delivery_worker_id=w.id AND j.status='FAILED' AND j.updated_at>=? AND j.updated_at<?) failed," +
                "(SELECT COUNT(*) FROM delivery_jobs j WHERE j.delivery_worker_id=w.id AND j.status IN ('ACCEPTED','ON_THE_WAY')) pending," +
                "(SELECT ROUND(AVG(TIMESTAMPDIFF(SECOND,COALESCE(j.on_the_way_at,j.accepted_at),j.delivered_at))/60,1) FROM delivery_jobs j WHERE j.delivery_worker_id=w.id AND j.status='DELIVERED' AND j.delivered_at>=? AND j.delivered_at<?) avg_minutes," +
                "(SELECT COALESCE(SUM(o.total_price),0) FROM delivery_jobs j JOIN orders o ON o.id=j.order_id WHERE j.delivery_worker_id=w.id AND j.status='DELIVERED' AND j.delivered_at>=? AND j.delivered_at<?) income " +
                "FROM delivery_app_workers w ORDER BY w.full_name", a, b, a, b, a, b, a, b, a, b))
            list.add(employee("COURIER", w, money));
        for (var w : safeList("SELECT w.id,w.worker_code code,w.full_name name,w.status," +
                "(SELECT COUNT(*) FROM warehouse_preparations p WHERE p.worker_code=w.worker_code AND p.started_at>=? AND p.started_at<?) assigned," +
                "(SELECT COUNT(*) FROM warehouse_preparations p WHERE p.worker_code=w.worker_code AND p.status='READY' AND p.ready_at>=? AND p.ready_at<?) completed," +
                "0 failed," +
                "(SELECT COUNT(*) FROM warehouse_preparations p JOIN orders o ON o.id=p.order_id WHERE p.worker_code=w.worker_code AND p.status IN ('PICKING','BLOCKED') AND o.status NOT IN ('CANCELLED','DELIVERED','RETURNED')) pending," +
                "(SELECT ROUND(AVG(TIMESTAMPDIFF(SECOND,p.started_at,p.ready_at))/60,1) FROM warehouse_preparations p WHERE p.worker_code=w.worker_code AND p.status='READY' AND p.ready_at>=? AND p.ready_at<?) avg_minutes," +
                "(SELECT COALESCE(SUM(o.total_price),0) FROM warehouse_preparations p JOIN orders o ON o.id=p.order_id WHERE p.worker_code=w.worker_code AND p.status='READY' AND p.ready_at>=? AND p.ready_at<?) income " +
                "FROM warehouse_workers w ORDER BY w.full_name", a, b, a, b, a, b, a, b))
            list.add(employee("WAREHOUSE", w, money));
        for (var w : safeList("SELECT u.id,u.login_id code,u.name,u.status,u.role FROM admin_users u ORDER BY u.name")) {
            String login = String.valueOf(w.get("code"));
            long receipts = count("SELECT COUNT(*) FROM warehouse_receipts WHERE created_by=? AND created_at>=? AND created_at<?", login, a, b);
            long receiptsDone = count("SELECT COUNT(*) FROM warehouse_receipts WHERE created_by=? AND status<>'DRAFT' AND created_at>=? AND created_at<?", login, a, b);
            long docs = count("SELECT COUNT(*) FROM inventory_documents WHERE created_by=? AND created_at>=? AND created_at<?", login, a, b);
            long docsDone = count("SELECT COUNT(*) FROM inventory_documents WHERE created_by=? AND status IN ('POSTED','VOIDED') AND created_at>=? AND created_at<?", login, a, b);
            w.put("assigned", receipts + docs); w.put("completed", receiptsDone + docsDone); w.put("failed", 0L);
            w.put("pending", count("SELECT COUNT(*) FROM warehouse_receipts WHERE created_by=? AND status='DRAFT'", login)
                    + count("SELECT COUNT(*) FROM inventory_documents WHERE created_by=? AND status IN ('DRAFT','COUNTED')", login));
            w.put("avg_minutes", null);
            w.put("income", dec("SELECT COALESCE(SUM(amount),0) FROM finance_documents WHERE created_by=? AND kind='INCOME' AND status='POSTED' AND doc_date BETWEEN ? AND ?", login, from, to));
            w.put("expenses", dec("SELECT COALESCE(SUM(amount),0) FROM finance_documents WHERE created_by=? AND kind='EXPENSE' AND status='POSTED' AND doc_date BETWEEN ? AND ?", login, from, to));
            w.put("cancelled_orders", count("SELECT COUNT(*) FROM orders o WHERE status='CANCELLED' AND status_actor=? AND " + CANCELLED_AT + ">=? AND " + CANCELLED_AT + "<?", login, a, b));
            list.add(employee("ADMIN", w, money));
        }
        return list;
    }

    private Map<String,Object> employee(String type, Map<String,Object> w, boolean money) {
        var e = new LinkedHashMap<String,Object>();
        e.put("type", type); e.put("id", w.get("id")); e.put("code", w.get("code")); e.put("name", w.get("name")); e.put("status", w.get("status"));
        if (w.get("role") != null) e.put("role", w.get("role"));
        long assigned = n(w.get("assigned")), completed = n(w.get("completed"));
        e.put("assigned", assigned); e.put("completed", completed); e.put("failed", n(w.get("failed"))); e.put("pending", n(w.get("pending")));
        e.put("completion_percent", assigned == 0 ? null : BigDecimal.valueOf(Math.min(completed, assigned) * 100.0 / assigned).setScale(1, RoundingMode.HALF_UP));
        e.put("avg_minutes", w.get("avg_minutes"));
        if (w.containsKey("cancelled_orders")) e.put("cancelled_orders", w.get("cancelled_orders"));
        if (money) { e.put("income", w.get("income") == null ? BigDecimal.ZERO : new BigDecimal(String.valueOf(w.get("income")))); e.put("expenses", w.get("expenses") == null ? BigDecimal.ZERO : w.get("expenses")); }
        return e;
    }

    // ---- helpers ------------------------------------------------------------------------------------------

    /** Start of a Tashkent day in UTC, as text the database compares with DATETIME columns. */
    static String utc(LocalDate day) { return day.atStartOfDay().minusHours(5).toString().replace('T', ' '); }
    static LocalDate date(String text, LocalDate fallback) {
        if (text == null || text.isBlank()) return fallback;
        try { return LocalDate.parse(text); } catch (RuntimeException ex) { throw new WarehouseException("WAREHOUSE_INVALID_INPUT"); }
    }
    /** A table missing on an older database (finance, inventory) counts as empty instead of failing the whole page. */
    private List<Map<String,Object>> safeList(String sql, Object... args) {
        try { return jdbc.queryForList(sql, args); } catch (DataAccessException ex) { return new ArrayList<>(); }
    }
    private long count(String sql, Object... args) {
        try { Long v = jdbc.queryForObject(sql, Long.class, args); return v == null ? 0 : v; } catch (DataAccessException ex) { return 0; }
    }
    private BigDecimal dec(String sql, Object... args) {
        try { BigDecimal v = jdbc.queryForObject(sql, BigDecimal.class, args); return v == null ? BigDecimal.ZERO : v; } catch (DataAccessException ex) { return BigDecimal.ZERO; }
    }
    static long n(Object v) { return v == null ? 0 : ((Number) v).longValue(); }
}
