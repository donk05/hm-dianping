-- ============================================================================
-- 「城隅 · CORNER」全栈焕新 V2 幂等数据库迁移脚本
-- 兼容 MySQL 5.7 / 8.0（含严格模式 NO_ZERO_DATE），重复执行安全无副作用。
-- ============================================================================

SET NAMES utf8mb4;

-- 1. 修复 tb_seckill_voucher 零值日期默认值（兼容 MySQL 严格模式）
ALTER TABLE `tb_seckill_voucher`
    MODIFY COLUMN `begin_time` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '生效时间',
    MODIFY COLUMN `end_time`   TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '失效时间';

-- ============================================================================
-- 2. 向后兼容扩列（通过 information_schema 动态判断，100% 幂等）
-- ============================================================================

-- 2.1 tb_seckill_voucher.init_stock
SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_seckill_voucher` ADD COLUMN `init_stock` INT(8) NOT NULL DEFAULT 0 COMMENT ''初始总库存，用于计算已抢百分比'' AFTER `stock`',
    'SELECT 1')
FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'tb_seckill_voucher' AND column_name = 'init_stock');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

UPDATE `tb_seckill_voucher` SET `init_stock` = `stock` WHERE `init_stock` <= 0 AND `stock` > 0;

-- 2.2 tb_shop 扩列：cover, tags, intro, phone, city, featured
SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_shop` ADD COLUMN `cover` VARCHAR(512) NULL DEFAULT NULL COMMENT ''店铺主封面图'' AFTER `type_id`',
    'SELECT 1')
FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'tb_shop' AND column_name = 'cover');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_shop` ADD COLUMN `tags` VARCHAR(255) NULL DEFAULT NULL COMMENT ''特色标签，逗号分隔'' AFTER `images`',
    'SELECT 1')
FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'tb_shop' AND column_name = 'tags');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_shop` ADD COLUMN `intro` VARCHAR(512) NULL DEFAULT NULL COMMENT ''主理人导语/店铺简介'' AFTER `tags`',
    'SELECT 1')
FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'tb_shop' AND column_name = 'intro');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_shop` ADD COLUMN `phone` VARCHAR(32) NULL DEFAULT NULL COMMENT ''联系电话'' AFTER `intro`',
    'SELECT 1')
FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'tb_shop' AND column_name = 'phone');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_shop` ADD COLUMN `city` VARCHAR(64) NULL DEFAULT ''杭州'' COMMENT ''所在城市'' AFTER `phone`',
    'SELECT 1')
FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'tb_shop' AND column_name = 'city');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_shop` ADD COLUMN `featured` TINYINT(1) UNSIGNED NOT NULL DEFAULT 0 COMMENT ''是否编辑精选：0否 1是'' AFTER `open_hours`',
    'SELECT 1')
FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'tb_shop' AND column_name = 'featured');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2.3 tb_blog 扩列：cover_width, cover_height, tags, favorites, views
SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_blog` ADD COLUMN `cover_width` INT(8) UNSIGNED NULL DEFAULT 800 COMMENT ''首图宽度(px)，用于零CLS瀑布流'' AFTER `images`',
    'SELECT 1')
FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'tb_blog' AND column_name = 'cover_width');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_blog` ADD COLUMN `cover_height` INT(8) UNSIGNED NULL DEFAULT 1000 COMMENT ''首图高度(px)，用于零CLS瀑布流'' AFTER `cover_width`',
    'SELECT 1')
FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'tb_blog' AND column_name = 'cover_height');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_blog` ADD COLUMN `tags` VARCHAR(255) NULL DEFAULT NULL COMMENT ''话题标签，逗号分隔'' AFTER `content`',
    'SELECT 1')
FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'tb_blog' AND column_name = 'tags');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_blog` ADD COLUMN `favorites` INT(8) UNSIGNED NOT NULL DEFAULT 0 COMMENT ''收藏数量'' AFTER `comments`',
    'SELECT 1')
FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'tb_blog' AND column_name = 'favorites');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_blog` ADD COLUMN `views` INT(10) UNSIGNED NOT NULL DEFAULT 0 COMMENT ''浏览数量'' AFTER `favorites`',
    'SELECT 1')
FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'tb_blog' AND column_name = 'views');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2.4 tb_voucher 扩列：cover, tag
SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_voucher` ADD COLUMN `cover` VARCHAR(512) NULL DEFAULT NULL COMMENT ''礼遇券封面图'' AFTER `sub_title`',
    'SELECT 1')
FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'tb_voucher' AND column_name = 'cover');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_voucher` ADD COLUMN `tag` VARCHAR(64) NULL DEFAULT NULL COMMENT ''活动角标'' AFTER `cover`',
    'SELECT 1')
FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'tb_voucher' AND column_name = 'tag');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ============================================================================
-- 3. 新增业务表：收藏夹 tb_favorite & 首页杂志专题横幅 tb_banner
-- ============================================================================

CREATE TABLE IF NOT EXISTS `tb_favorite` (
    `id`          BIGINT(20) UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`     BIGINT(20) UNSIGNED NOT NULL COMMENT '用户ID',
    `target_type` TINYINT(2) UNSIGNED NOT NULL COMMENT '收藏目标类型：1商户 2笔记',
    `target_id`   BIGINT(20) UNSIGNED NOT NULL COMMENT '收藏目标ID',
    `create_time` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '收藏时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_favorite_user_target` (`user_id`, `target_type`, `target_id`),
    KEY `idx_favorite_target` (`target_type`, `target_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户心愿单与收藏夹表';

CREATE TABLE IF NOT EXISTS `tb_banner` (
    `id`          BIGINT(20) UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `title`       VARCHAR(128) NOT NULL COMMENT '主标题',
    `sub_title`   VARCHAR(255) NULL DEFAULT NULL COMMENT '副标题/导语',
    `tag`         VARCHAR(64) NULL DEFAULT NULL COMMENT '期刊栏目角标，如 ISSUE 01 · 城市企划',
    `image`       VARCHAR(512) NOT NULL COMMENT '横幅视觉图片路径',
    `target_type` VARCHAR(32) NOT NULL DEFAULT 'shop' COMMENT '跳转类型：shop / blog / drops / nearby',
    `target_id`   BIGINT(20) UNSIGNED NULL DEFAULT NULL COMMENT '关联目标ID',
    `sort`        INT(4) UNSIGNED NOT NULL DEFAULT 1 COMMENT '排序权重，越小越靠前',
    `status`      TINYINT(1) UNSIGNED NOT NULL DEFAULT 1 COMMENT '状态：1上架 0下架',
    `begin_time`  DATETIME NULL DEFAULT NULL COMMENT '生效开始时间(空表示不限)',
    `end_time`    DATETIME NULL DEFAULT NULL COMMENT '生效结束时间(空表示不限)',
    `create_time` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_banner_status_sort` (`status`, `sort`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '首页杂志专题横幅表';

CREATE TABLE IF NOT EXISTS `tb_notification` (
    `id`          BIGINT(20) UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`     BIGINT(20) UNSIGNED NOT NULL COMMENT '接收通知用户ID',
    `actor_id`    BIGINT(20) UNSIGNED NOT NULL COMMENT '触发互动用户ID',
    `type`        TINYINT(2) UNSIGNED NOT NULL COMMENT '通知类型：1点赞笔记 2评论回复 3新增关注',
    `target_type` TINYINT(2) UNSIGNED NOT NULL COMMENT '目标类型：1笔记 2评论 3用户',
    `target_id`   BIGINT(20) UNSIGNED NOT NULL COMMENT '目标ID（笔记ID或用户ID）',
    `content`     VARCHAR(255) NULL DEFAULT NULL COMMENT '互动内容摘要',
    `is_read`     TINYINT(1) UNSIGNED NOT NULL DEFAULT 0 COMMENT '是否已读：0未读 1已读',
    `create_time` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_notification_user_read_time` (`user_id`, `is_read`, `create_time`),
    KEY `idx_notification_user_type_time` (`user_id`, `type`, `create_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '互动消息通知表（RocketMQ 异步解耦写入）';

CREATE TABLE IF NOT EXISTS `tb_user_sign` (
    `id`          BIGINT(20) UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`     BIGINT(20) UNSIGNED NOT NULL COMMENT '用户ID',
    `sign_date`   DATE NOT NULL COMMENT '签到日期(yyyy-MM-dd)',
    `create_time` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '签到时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_sign_user_date` (`user_id`, `sign_date`),
    KEY `idx_user_sign_date` (`sign_date`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户每日签到持久化表（Redis BitMap 真源与积分防重兜底）';

-- ============================================================================
-- 4. 补齐高频查询复合索引与唯一约束（幂等）
-- ============================================================================

-- 4.1 tb_blog(shop_id) & tb_blog(user_id, create_time)
SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_blog` ADD INDEX `idx_blog_shop_id` (`shop_id`)',
    'SELECT 1')
FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'tb_blog' AND index_name = 'idx_blog_shop_id');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_blog` ADD INDEX `idx_blog_user_create` (`user_id`, `create_time`)',
    'SELECT 1')
FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'tb_blog' AND index_name = 'idx_blog_user_create');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 4.2 tb_blog_comments(blog_id, parent_id, status)
SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_blog_comments` ADD INDEX `idx_comments_blog_parent_status` (`blog_id`, `parent_id`, `status`)',
    'SELECT 1')
FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'tb_blog_comments' AND index_name = 'idx_comments_blog_parent_status');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 4.3 tb_follow 先清理可能存在的历史重复关注，再补唯一索引与粉丝反向索引
DELETE f1 FROM `tb_follow` f1
INNER JOIN `tb_follow` f2
    ON f1.`user_id` = f2.`user_id`
   AND f1.`follow_user_id` = f2.`follow_user_id`
   AND f1.`id` > f2.`id`;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_follow` ADD UNIQUE INDEX `uk_follow_user_target` (`user_id`, `follow_user_id`)',
    'SELECT 1')
FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'tb_follow' AND index_name = 'uk_follow_user_target');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_follow` ADD INDEX `idx_follow_target` (`follow_user_id`)',
    'SELECT 1')
FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'tb_follow' AND index_name = 'idx_follow_target');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 4.4 tb_voucher_order 个人订单列表索引 & 超时未支付扫表索引
SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_voucher_order` ADD INDEX `idx_order_user_status_create` (`user_id`, `status`, `create_time`)',
    'SELECT 1')
FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'tb_voucher_order' AND index_name = 'idx_order_user_status_create');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_voucher_order` ADD INDEX `idx_order_status_create` (`status`, `create_time`)',
    'SELECT 1')
FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'tb_voucher_order' AND index_name = 'idx_order_status_create');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 4.5 确保 tb_voucher_order 一人一单唯一索引存在（与 rocketmq-seckill-migration.sql 对齐）
SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE `tb_voucher_order` ADD UNIQUE INDEX `uk_voucher_order_user_voucher` (`user_id`, `voucher_id`)',
    'SELECT 1')
FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'tb_voucher_order' AND index_name = 'uk_voucher_order_user_voucher');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
