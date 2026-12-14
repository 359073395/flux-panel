package com.admin.service;

import com.admin.common.lang.R;
import com.admin.common.utils.JwtUtil;
import com.admin.entity.ChainTunnel;
import com.admin.entity.Node;
import com.admin.entity.UserTunnel;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Records and queries per-hour, per-day, per-month, and per-node traffic statistics in SQLite.
 */
@Slf4j
@Service
public class FlowStatsService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    @Resource
    private JdbcTemplate jdbcTemplate;

    @Resource
    private NodeService nodeService;

    @Resource
    private UserTunnelService userTunnelService;

    @Resource
    private ChainTunnelService chainTunnelService;

    /**
     * Atomically accumulates reported upload/download bytes into the current hour bucket.
     */
    public synchronized void recordFlow(Long nodeId, Long userId, long inFlow, long outFlow) {
        if (nodeId == null || userId == null || (inFlow <= 0 && outFlow <= 0)) {
            return;
        }
        long safeIn = Math.max(0L, inFlow);
        long safeOut = Math.max(0L, outFlow);
        long safeTotal = safeIn + safeOut;
        LocalDateTime now = LocalDateTime.now(ZONE);
        String statDate = now.format(DateTimeFormatter.ISO_LOCAL_DATE);
        String statMonth = now.format(DateTimeFormatter.ofPattern("yyyy-MM"));
        int statHour = now.getHour();
        long updatedTime = System.currentTimeMillis();

        try {
            jdbcTemplate.update(
                    "INSERT INTO flow_hourly_stats " +
                            "(stat_date, stat_month, stat_hour, node_id, user_id, in_flow, out_flow, total_flow, updated_time) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                            "ON CONFLICT (stat_date, stat_hour, node_id, user_id) DO UPDATE SET " +
                            "in_flow = flow_hourly_stats.in_flow + excluded.in_flow, " +
                            "out_flow = flow_hourly_stats.out_flow + excluded.out_flow, " +
                            "total_flow = flow_hourly_stats.total_flow + excluded.total_flow, " +
                            "updated_time = excluded.updated_time",
                    statDate, statMonth, statHour, nodeId, userId, safeIn, safeOut, safeTotal, updatedTime
            );
        } catch (Exception e) {
            log.warn("写入流量日/月明细统计失败 nodeId={} userId={}: {}", nodeId, userId, e.getMessage());
        }
    }

    /**
     * Queries hourly (day mode) or daily (month mode) traffic plus per-node breakdown.
     */
    public R queryFlowStats(Map<String, Object> params) {
        Integer currentUserId = JwtUtil.getUserIdFromToken();
        Integer roleId = JwtUtil.getRoleIdFromToken();
        if (currentUserId == null) {
            return R.err("用户未登录或token无效");
        }
        boolean isAdmin = roleId != null && roleId == 0;

        String mode = params != null && params.get("mode") != null
                ? String.valueOf(params.get("mode")).trim().toLowerCase(Locale.ROOT)
                : "day";
        if (!"month".equals(mode)) {
            mode = "day";
        }

        LocalDate today = LocalDate.now(ZONE);
        String dateStr = params != null && params.get("date") != null
                ? String.valueOf(params.get("date")).trim()
                : today.format(DateTimeFormatter.ISO_LOCAL_DATE);
        if (StringUtils.isBlank(dateStr)) {
            dateStr = today.format(DateTimeFormatter.ISO_LOCAL_DATE);
        }

        String monthStr = params != null && params.get("month") != null
                ? String.valueOf(params.get("month")).trim()
                : today.format(DateTimeFormatter.ofPattern("yyyy-MM"));
        if (StringUtils.isBlank(monthStr)) {
            monthStr = today.format(DateTimeFormatter.ofPattern("yyyy-MM"));
        }

        LocalDate parsedDate;
        YearMonth parsedMonth;
        try {
            parsedDate = LocalDate.parse(dateStr, DateTimeFormatter.ISO_LOCAL_DATE);
        } catch (Exception e) {
            return R.err("日期格式无效，应为 YYYY-MM-DD");
        }
        try {
            parsedMonth = YearMonth.parse(monthStr, DateTimeFormatter.ofPattern("yyyy-MM"));
        } catch (Exception e) {
            return R.err("月份格式无效，应为 YYYY-MM");
        }

        Long nodeId = null;
        if (params != null && params.get("nodeId") != null && StringUtils.isNotBlank(String.valueOf(params.get("nodeId")))) {
            try {
                long rawNodeId = Long.parseLong(String.valueOf(params.get("nodeId")).trim());
                if (rawNodeId > 0) {
                    nodeId = rawNodeId;
                }
            } catch (NumberFormatException ignored) {
                return R.err("服务器ID格式无效");
            }
        }

        List<Node> accessibleNodes = resolveAccessibleNodes(isAdmin, currentUserId.longValue());
        Map<Long, Node> nodeMap = new LinkedHashMap<>();
        for (Node n : accessibleNodes) {
            nodeMap.put(n.getId(), n);
        }
        if (nodeId != null && !isAdmin && !nodeMap.containsKey(nodeId)) {
            return R.err("无权限查看该服务器流量统计");
        }

        List<Map<String, Object>> points = new ArrayList<>();
        long sumIn = 0L;
        long sumOut = 0L;
        long sumTotal = 0L;

        if ("day".equals(mode)) {
            Map<Integer, long[]> hourMap = queryDayBuckets(dateStr, nodeId, isAdmin ? null : currentUserId.longValue());
            for (int h = 0; h < 24; h++) {
                long[] vals = hourMap.getOrDefault(h, new long[]{0L, 0L, 0L});
                sumIn += vals[0];
                sumOut += vals[1];
                sumTotal += vals[2];
                Map<String, Object> pt = new LinkedHashMap<>();
                pt.put("key", String.format("%02d", h));
                pt.put("label", String.format("%02d:00", h));
                pt.put("inFlow", vals[0]);
                pt.put("outFlow", vals[1]);
                pt.put("totalFlow", vals[2]);
                points.add(pt);
            }
        } else {
            Map<String, long[]> dayMap = queryMonthBuckets(monthStr, nodeId, isAdmin ? null : currentUserId.longValue());
            int daysInMonth = parsedMonth.lengthOfMonth();
            for (int d = 1; d <= daysInMonth; d++) {
                String fullDate = parsedMonth.atDay(d).format(DateTimeFormatter.ISO_LOCAL_DATE);
                long[] vals = dayMap.getOrDefault(fullDate, new long[]{0L, 0L, 0L});
                sumIn += vals[0];
                sumOut += vals[1];
                sumTotal += vals[2];
                Map<String, Object> pt = new LinkedHashMap<>();
                pt.put("key", fullDate);
                pt.put("label", String.format("%02d-%02d", parsedMonth.getMonthValue(), d));
                pt.put("inFlow", vals[0]);
                pt.put("outFlow", vals[1]);
                pt.put("totalFlow", vals[2]);
                points.add(pt);
            }
        }

        List<Map<String, Object>> nodeBreakdown = buildNodeBreakdown(
                mode,
                "day".equals(mode) ? dateStr : monthStr,
                isAdmin ? null : currentUserId.longValue(),
                accessibleNodes
        );

        List<Map<String, Object>> nodeOptions = new ArrayList<>();
        for (Node n : accessibleNodes) {
            Map<String, Object> opt = new LinkedHashMap<>();
            opt.put("id", n.getId());
            opt.put("name", n.getName());
            opt.put("status", n.getStatus());
            nodeOptions.add(opt);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mode", mode);
        result.put("date", parsedDate.format(DateTimeFormatter.ISO_LOCAL_DATE));
        result.put("month", parsedMonth.format(DateTimeFormatter.ofPattern("yyyy-MM")));
        result.put("nodeId", nodeId);
        result.put("totalInFlow", sumIn);
        result.put("totalOutFlow", sumOut);
        result.put("totalFlow", sumTotal);
        result.put("points", points);
        result.put("nodeBreakdown", nodeBreakdown);
        result.put("nodes", nodeOptions);
        return R.ok(result);
    }

    private List<Node> resolveAccessibleNodes(boolean isAdmin, Long userId) {
        if (isAdmin) {
            return nodeService.list(new QueryWrapper<Node>().orderByAsc("id"));
        }
        List<UserTunnel> perms = userTunnelService.list(new QueryWrapper<UserTunnel>().eq("user_id", userId));
        if (perms.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Long> tunnelIds = new LinkedHashSet<>();
        for (UserTunnel ut : perms) {
            if (ut.getTunnelId() != null) {
                tunnelIds.add(ut.getTunnelId().longValue());
            }
        }
        if (tunnelIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<ChainTunnel> entryChains = chainTunnelService.list(
                new QueryWrapper<ChainTunnel>().in("tunnel_id", tunnelIds).eq("chain_type", 1)
        );
        Set<Long> nodeIds = new LinkedHashSet<>();
        for (ChainTunnel ct : entryChains) {
            if (ct.getNodeId() != null) {
                nodeIds.add(ct.getNodeId());
            }
        }
        if (nodeIds.isEmpty()) {
            return Collections.emptyList();
        }
        return nodeService.list(new QueryWrapper<Node>().in("id", nodeIds).orderByAsc("id"));
    }

    private Map<Integer, long[]> queryDayBuckets(String statDate, Long nodeId, Long userIdFilter) {
        StringBuilder sql = new StringBuilder(
                "SELECT stat_hour, COALESCE(SUM(in_flow), 0) AS in_sum, COALESCE(SUM(out_flow), 0) AS out_sum, COALESCE(SUM(total_flow), 0) AS total_sum " +
                        "FROM flow_hourly_stats WHERE stat_date = ?"
        );
        List<Object> args = new ArrayList<>();
        args.add(statDate);
        if (nodeId != null) {
            sql.append(" AND node_id = ?");
            args.add(nodeId);
        }
        if (userIdFilter != null) {
            sql.append(" AND user_id = ?");
            args.add(userIdFilter);
        }
        sql.append(" GROUP BY stat_hour");

        Map<Integer, long[]> map = new HashMap<>();
        jdbcTemplate.query(sql.toString(), rs -> {
            int hour = rs.getInt("stat_hour");
            map.put(hour, new long[]{
                    rs.getLong("in_sum"),
                    rs.getLong("out_sum"),
                    rs.getLong("total_sum")
            });
        }, args.toArray());
        return map;
    }

    private Map<String, long[]> queryMonthBuckets(String statMonth, Long nodeId, Long userIdFilter) {
        StringBuilder sql = new StringBuilder(
                "SELECT stat_date, COALESCE(SUM(in_flow), 0) AS in_sum, COALESCE(SUM(out_flow), 0) AS out_sum, COALESCE(SUM(total_flow), 0) AS total_sum " +
                        "FROM flow_hourly_stats WHERE stat_month = ?"
        );
        List<Object> args = new ArrayList<>();
        args.add(statMonth);
        if (nodeId != null) {
            sql.append(" AND node_id = ?");
            args.add(nodeId);
        }
        if (userIdFilter != null) {
            sql.append(" AND user_id = ?");
            args.add(userIdFilter);
        }
        sql.append(" GROUP BY stat_date");

        Map<String, long[]> map = new HashMap<>();
        jdbcTemplate.query(sql.toString(), rs -> {
            String day = rs.getString("stat_date");
            map.put(day, new long[]{
                    rs.getLong("in_sum"),
                    rs.getLong("out_sum"),
                    rs.getLong("total_sum")
            });
        }, args.toArray());
        return map;
    }

    private List<Map<String, Object>> buildNodeBreakdown(String mode, String periodKey, Long userIdFilter, List<Node> accessibleNodes) {
        String column = "day".equals(mode) ? "stat_date" : "stat_month";
        StringBuilder sql = new StringBuilder(
                "SELECT node_id, COALESCE(SUM(in_flow), 0) AS in_sum, COALESCE(SUM(out_flow), 0) AS out_sum, COALESCE(SUM(total_flow), 0) AS total_sum " +
                        "FROM flow_hourly_stats WHERE " + column + " = ?"
        );
        List<Object> args = new ArrayList<>();
        args.add(periodKey);
        if (userIdFilter != null) {
            sql.append(" AND user_id = ?");
            args.add(userIdFilter);
        }
        sql.append(" GROUP BY node_id");

        Map<Long, long[]> statsByNode = new HashMap<>();
        jdbcTemplate.query(sql.toString(), rs -> {
            statsByNode.put(rs.getLong("node_id"), new long[]{
                    rs.getLong("in_sum"),
                    rs.getLong("out_sum"),
                    rs.getLong("total_sum")
            });
        }, args.toArray());

        List<Map<String, Object>> rows = new ArrayList<>();
        Set<Long> seenNodeIds = new HashSet<>();
        for (Node node : accessibleNodes) {
            seenNodeIds.add(node.getId());
            long[] vals = statsByNode.getOrDefault(node.getId(), new long[]{0L, 0L, 0L});
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("nodeId", node.getId());
            item.put("nodeName", node.getName());
            item.put("status", node.getStatus());
            item.put("inFlow", vals[0]);
            item.put("outFlow", vals[1]);
            item.put("totalFlow", vals[2]);
            rows.add(item);
        }

        if (userIdFilter == null) {
            for (Map.Entry<Long, long[]> entry : statsByNode.entrySet()) {
                if (!seenNodeIds.contains(entry.getKey())) {
                    long[] vals = entry.getValue();
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("nodeId", entry.getKey());
                    item.put("nodeName", "已删除节点 #" + entry.getKey());
                    item.put("status", 0);
                    item.put("inFlow", vals[0]);
                    item.put("outFlow", vals[1]);
                    item.put("totalFlow", vals[2]);
                    rows.add(item);
                }
            }
        }

        rows.sort((a, b) -> Long.compare((Long) b.get("totalFlow"), (Long) a.get("totalFlow")));
        return rows;
    }
}
