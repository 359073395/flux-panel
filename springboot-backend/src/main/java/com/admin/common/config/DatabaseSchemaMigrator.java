package com.admin.common.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.HashSet;
import java.util.Set;

/**
 * Ensures new SQLite columns and flow analytics tables exist on upgraded 2.0.x installations
 * without touching any existing relays, tunnels, forwards, or user records.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class DatabaseSchemaMigrator implements ApplicationRunner {

    @Resource
    private JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        // SOCKS5 / HTTP proxy forwarding columns on forward
        ensureColumn("forward", "forward_type",
                "ALTER TABLE forward ADD COLUMN forward_type INTEGER NOT NULL DEFAULT 0");
        ensureColumn("forward", "in_protocol",
                "ALTER TABLE forward ADD COLUMN in_protocol VARCHAR(20) NOT NULL DEFAULT 'auto'");
        ensureColumn("forward", "in_user",
                "ALTER TABLE forward ADD COLUMN in_user VARCHAR(100)");
        ensureColumn("forward", "in_pass",
                "ALTER TABLE forward ADD COLUMN in_pass VARCHAR(100)");
        ensureColumn("forward", "inx",
                "ALTER TABLE forward ADD COLUMN inx INTEGER NOT NULL DEFAULT 0");

        // Ensure 2.0.2-beta -> 2.0.7-beta columns also exist on older SQLite databases
        ensureColumn("node", "tcp_listen_addr",
                "ALTER TABLE node ADD COLUMN tcp_listen_addr VARCHAR(100) NOT NULL DEFAULT '[::]'");
        ensureColumn("node", "udp_listen_addr",
                "ALTER TABLE node ADD COLUMN udp_listen_addr VARCHAR(100) NOT NULL DEFAULT '[::]'");
        ensureColumn("node", "interface_name",
                "ALTER TABLE node ADD COLUMN interface_name VARCHAR(200)");
        ensureColumn("node", "version",
                "ALTER TABLE node ADD COLUMN version VARCHAR(100)");
        ensureColumn("tunnel", "traffic_ratio",
                "ALTER TABLE tunnel ADD COLUMN traffic_ratio REAL NOT NULL DEFAULT 1.0");
        ensureColumn("tunnel", "protocol",
                "ALTER TABLE tunnel ADD COLUMN protocol VARCHAR(10) NOT NULL DEFAULT 'tls'");
        ensureColumn("tunnel", "in_ip",
                "ALTER TABLE tunnel ADD COLUMN in_ip TEXT");

        ensureFlowHourlyStatsTable();
    }

    private void ensureColumn(String tableName, String columnName, String alterSql) {
        try {
            Set<String> existingCols = new HashSet<>();
            jdbcTemplate.query("PRAGMA table_info(" + tableName + ")", rs -> {
                String name = rs.getString("name");
                if (name != null) {
                    existingCols.add(name.toLowerCase());
                }
            });
            if (!existingCols.contains(columnName.toLowerCase())) {
                jdbcTemplate.execute(alterSql);
                log.info("自动迁移 SQLite 字段 {}.{} 成功", tableName, columnName);
            }
        } catch (Exception e) {
            log.warn("检查或迁移 SQLite 字段 {}.{} 时出错: {}", tableName, columnName, e.getMessage());
        }
    }

    private void ensureFlowHourlyStatsTable() {
        try {
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS flow_hourly_stats (" +
                            "  id INTEGER PRIMARY KEY AUTOINCREMENT," +
                            "  stat_date VARCHAR(10) NOT NULL," +
                            "  stat_month VARCHAR(7) NOT NULL," +
                            "  stat_hour INTEGER NOT NULL," +
                            "  node_id INTEGER NOT NULL," +
                            "  user_id INTEGER NOT NULL," +
                            "  in_flow INTEGER NOT NULL DEFAULT 0," +
                            "  out_flow INTEGER NOT NULL DEFAULT 0," +
                            "  total_flow INTEGER NOT NULL DEFAULT 0," +
                            "  updated_time INTEGER NOT NULL DEFAULT 0," +
                            "  UNIQUE (stat_date, stat_hour, node_id, user_id)" +
                            ")"
            );
            jdbcTemplate.execute(
                    "CREATE INDEX IF NOT EXISTS idx_flow_hourly_month ON flow_hourly_stats (stat_month, node_id, user_id)"
            );
        } catch (Exception e) {
            log.warn("自动创建 flow_hourly_stats 表失败: {}", e.getMessage());
        }
    }
}
