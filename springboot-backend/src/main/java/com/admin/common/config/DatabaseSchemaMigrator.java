package com.admin.common.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * Ensures new columns exist on upgraded installations without wiping existing MySQL data.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class DatabaseSchemaMigrator implements ApplicationRunner {

    @Resource
    private JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        ensureColumn("forward", "forward_type",
                "ALTER TABLE `forward` ADD COLUMN `forward_type` INT(10) NOT NULL DEFAULT 0 COMMENT '0=端口转发,1=代理中转(SOCKS5/HTTP)'");
        ensureColumn("forward", "in_protocol",
                "ALTER TABLE `forward` ADD COLUMN `in_protocol` VARCHAR(20) NOT NULL DEFAULT 'auto' COMMENT '入口代理协议:auto/socks5/http'");
        ensureColumn("forward", "in_user",
                "ALTER TABLE `forward` ADD COLUMN `in_user` VARCHAR(100) DEFAULT NULL COMMENT '入口代理用户名'");
        ensureColumn("forward", "in_pass",
                "ALTER TABLE `forward` ADD COLUMN `in_pass` VARCHAR(100) DEFAULT NULL COMMENT '入口代理密码'");
        ensureFlowHourlyStatsTable();
    }

    private void ensureFlowHourlyStatsTable() {
        try {
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS `flow_hourly_stats` (" +
                            "  `id` BIGINT(20) NOT NULL AUTO_INCREMENT," +
                            "  `stat_date` VARCHAR(10) NOT NULL COMMENT 'yyyy-MM-dd'," +
                            "  `stat_month` VARCHAR(7) NOT NULL COMMENT 'yyyy-MM'," +
                            "  `stat_hour` INT(4) NOT NULL COMMENT '0-23'," +
                            "  `node_id` BIGINT(20) NOT NULL," +
                            "  `user_id` BIGINT(20) NOT NULL," +
                            "  `in_flow` BIGINT(20) NOT NULL DEFAULT 0," +
                            "  `out_flow` BIGINT(20) NOT NULL DEFAULT 0," +
                            "  `total_flow` BIGINT(20) NOT NULL DEFAULT 0," +
                            "  `updated_time` BIGINT(20) NOT NULL DEFAULT 0," +
                            "  PRIMARY KEY (`id`)," +
                            "  UNIQUE KEY `uk_date_hour_node_user` (`stat_date`, `stat_hour`, `node_id`, `user_id`)," +
                            "  KEY `idx_month_node_user` (`stat_month`, `node_id`, `user_id`)" +
                            ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4"
            );
        } catch (Exception e) {
            log.warn("自动创建 flow_hourly_stats 表失败: {}", e.getMessage());
        }
    }

    private void ensureColumn(String tableName, String columnName, String alterSql) {
        try {
            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(1) FROM information_schema.COLUMNS " +
                            "WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?",
                    Integer.class, tableName, columnName);
            if (count == null || count == 0) {
                jdbcTemplate.execute(alterSql);
                log.info("自动迁移数据库字段 {}.{} 成功", tableName, columnName);
            }
        } catch (Exception e) {
            log.warn("检查或迁移数据库字段 {}.{} 时出错: {}", tableName, columnName, e.getMessage());
        }
    }
}
