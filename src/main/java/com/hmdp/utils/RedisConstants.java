package com.hmdp.utils;

public class RedisConstants {
    public static final String LOGIN_CODE_KEY = "login:code:";
    public static final Long LOGIN_CODE_TTL = 2L;
    public static final String LOGIN_CODE_COOLDOWN_KEY = "login:code:cooldown:";
    public static final Long LOGIN_CODE_COOLDOWN_TTL = 60L;
    public static final String LOCK_USER_REGISTER_KEY = "lock:user:register:";
    public static final String LOGIN_USER_KEY = "login:token:";
    public static final Long LOGIN_USER_TTL = 30L;

    public static final Long CACHE_NULL_TTL = 2L;
    public static final Long CACHE_NULL_JITTER_MAX_SECONDS = 60L;

    public static final Long CACHE_SHOP_TTL = 30L;
    public static final Long CACHE_TTL_JITTER_MAX_SECONDS = 300L;
    public static final String CACHE_SHOP_KEY = "cache:shop:";
    public static final String BLOOM_SHOP_KEY = "bloom:shop:id";

    public static final String LOCK_SHOP_KEY = "lock:shop:";
    public static final Long LOCK_SHOP_TTL = 10L;

    public static final String SECKILL_STOCK_KEY = "seckill:stock:";
    public static final String SECKILL_ORDER_KEY = "seckill:order:";
    public static final String SECKILL_RESERVATION_KEY = "seckill:reservation:";
    public static final String SECKILL_META_KEY = "seckill:meta:";
    public static final String SECKILL_GLOBAL_RATE_KEY = "rate:seckill:global";
    public static final String SECKILL_USER_RATE_KEY = "rate:seckill:user:";
    public static final String SECKILL_ORDER_ROLLBACK_KEY = "seckill:order:rollback:";
    public static final String LOCK_ORDER_KEY = "lock:order:";

    public static final String BLOG_LIKED_KEY = "blog:liked:";
    public static final String BLOG_HOT_KEY = "blog:hot";
    public static final String LOCK_BLOG_LIKE_KEY = "lock:blog:like:";
    public static final String COMMENT_LIKED_KEY = "comment:liked:";
    public static final String LOCK_COMMENT_LIKE_KEY = "lock:comment:like:";
    public static final String FEED_KEY = "feed:";
    public static final String FOLLOWS_KEY = "follows:";
    public static final Long FOLLOWS_TTL = 30L;
    public static final String LOCK_FOLLOW_KEY = "lock:follow:";
    public static final String SHOP_GEO_KEY = "shop:geo:";
    public static final String SHOP_GEO_ALL_KEY = "shop:geo:all";
    public static final String USER_SIGN_KEY = "sign:";
    public static final Long USER_SIGN_TTL_DAYS = 45L;
    public static final Long USER_SIGN_EMPTY_TTL_MINUTES = 5L;

    public static final String CACHE_SHOP_TYPE_KEY = "cache:shop:type";
    public static final Long CACHE_SHOP_TYPE_TTL = 30L;
    public static final String LOCK_SHOP_TYPE_KEY = "lock:shop:type";

    public static final String CACHE_HOME_KEY = "cache:home:";
    public static final String LOCK_HOME_KEY = "lock:home:";
    public static final Long CACHE_HOME_TTL = 10L;
    public static final String UV_SITE_KEY = "uv:site:";
    public static final String UV_SHOP_KEY = "uv:shop:";
    public static final String UV_BLOG_KEY = "uv:blog:";
    public static final String SEARCH_HOT_KEY = "search:hot";
    public static final String NOTIFICATION_UNREAD_KEY = "notify:unread:";
    public static final Long NOTIFICATION_UNREAD_TTL = 10L;
}
