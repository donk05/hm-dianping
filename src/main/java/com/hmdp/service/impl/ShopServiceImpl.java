package com.hmdp.service.impl;

import cn.hutool.core.util.BooleanUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.dto.Result;
import com.hmdp.entity.Shop;
import com.hmdp.mapper.ShopMapper;
import com.hmdp.mapper.ShopTypeMapper;
import com.hmdp.service.IShopService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.utils.CacheClient;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.RedisData;
import com.hmdp.utils.SystemConstants;
import com.sun.xml.internal.bind.v2.TODO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
public class ShopServiceImpl extends ServiceImpl<ShopMapper, Shop> implements IShopService {

    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private CacheClient cacheClient;
    @Autowired
    private ShopTypeMapper shopTypeMapper;

    @Override
    public Result queryById(Long id) {
        //调用缓存穿透
        //Shop shop = queryWithPassTrough(id);
//        Shop shop =cacheClient
//                .queryWithPassTrough(RedisConstants.CACHE_SHOP_KEY,id,Shop.class,id2->getById(id2),RedisConstants.CACHE_SHOP_TTL,TimeUnit.MINUTES);

//        互斥锁解决缓存击穿
//        Shop shop = queryWithMutex(id);

        //逻辑过期解决缓存击穿
        //Shop shop = queryWithLogicalExpire(id);
        Shop shop=cacheClient.queryWithLogicalExpire(RedisConstants.CACHE_SHOP_KEY,id, Shop.class,this::getById,RedisConstants.CACHE_SHOP_TTL,TimeUnit.MINUTES);


        if (shop == null) {
            return Result.fail("店铺不存在");
        }
        //3返回
        return Result.ok(shop);
    }

    //创建线程池
    private static final ExecutorService CACHE_REBUILD_EXECUTOR= Executors.newFixedThreadPool(10);

/*
    //逻辑时间解决方案
    public Shop queryWithLogicalExpire(Long id){

        //从redis查缓存
        String shopJson = stringRedisTemplate.opsForValue().get(RedisConstants.CACHE_SHOP_KEY + id);
        //判断是否存在
        if (StrUtil.isBlank(shopJson)) {
            //1.未命中，直接返回
            return null;
        }

        //2.命中，把json反序列化为对象，判断过期时间
        RedisData redisData = JSONUtil.toBean(shopJson, RedisData.class);
        LocalDateTime expireTime = redisData.getExpireTime();
        JSONObject shopJsonObject = (JSONObject) redisData.getData();
        Shop shop = JSONUtil.toBean(shopJsonObject, Shop.class);
        //2.1未过期，返回店铺信息
        if(expireTime.isAfter(LocalDateTime.now())){
            return shop;
        }

        //2.2过期，缓存重建
        //3.缓存重建
        //3.1获取互斥锁
        String lockKey=RedisConstants.LOCK_SHOP_KEY+id;
        boolean lock = tryLock(lockKey);

        //3.1.1获取成功，开启独立线程，实现缓存重建
        if(lock){
//            //此时获取锁成功，需要再次驾车呢redis缓存是否存在
//            //从redis查缓存
//            shopJson = stringRedisTemplate.opsForValue().get(RedisConstants.CACHE_SHOP_KEY + id);
//            //判断是否存在
//            if (StrUtil.isNotBlank(shopJson)) {
//                //1.存在，直接返回
//                shop = JSONUtil.toBean(shopJson, Shop.class);
//                return shop;
//            }

            // 开启独立线程
            CACHE_REBUILD_EXECUTOR.submit(()->{
                try {
                    //重建缓存
                    this.saveShoptoRedis(id,20L);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }finally {
                    //释放锁
                    unLock(lockKey);
                }

            });
        }
        //3.1.2失败，返回过期的 店铺信息
        return shop;

    }
*/

    //互斥锁解决方案
    /*public Shop queryWithMutex(Long id){

        //从redis查缓存
        String shopJson = stringRedisTemplate.opsForValue().get(RedisConstants.CACHE_SHOP_KEY + id);
        //判断是否存在
        if (StrUtil.isNotBlank(shopJson)) {
            //1.存在，直接返回
            Shop shop = JSONUtil.toBean(shopJson, Shop.class);
            return shop;
        }
        //判断命中的是否是空值
        if (shopJson != null) {
            return null;

        }

        //2.实现缓存重建
        //2.1获取互斥锁(每个店铺都有一个锁key)
        String lockKey = RedisConstants.LOCK_SHOP_KEY + id;
        Shop shop = null;
        boolean idLock = tryLock(lockKey);
            //2.2判断获取是否成功
            //防止线程之间return后主席那个finally删掉别人的锁
                   if (!isLock) {
                  try {
                      Thread.sleep(50);
                  } catch (InterruptedException e) {
                      Thread.currentThread().interrupt();   // 恢复中断标记，好习惯
                      throw new RuntimeException(e);
                  }
                  return queryWithMutex(id);
              }
        try {


            //此时获取锁成功，需要再次驾车呢redis缓存是否存在
                //从redis查缓存
                shopJson = stringRedisTemplate.opsForValue().get(RedisConstants.CACHE_SHOP_KEY + id);
                //判断是否存在
                if (StrUtil.isNotBlank(shopJson)) {
                    //1.存在，直接返回
                    shop = JSONUtil.toBean(shopJson, Shop.class);
                    return shop;
                }
                //判断命中的是否是空值
                if (shopJson != null) {
                    return null;

                }
            //2.4成功（并且此时redis缓存还是不存在），根据id查询数据库

            //2.不存在，根据id查询数据库，就是下面的
            shop = getById(id);
//            //模拟重构的延时
//            Thread.sleep(200);
            //2.1不存在，返回错误
            if (shop == null) {
                //把空值写入redis(缓存穿透的空值解决办法)
                stringRedisTemplate.opsForValue().set(RedisConstants.CACHE_SHOP_KEY+id,"",RedisConstants.CACHE_NULL_TTL, TimeUnit.MINUTES);

                return null;
            }

            //2.2存在，写入redis
            //过期时间，线程安全问题的兜底方案
            stringRedisTemplate.opsForValue().set(RedisConstants.CACHE_SHOP_KEY+id,JSONUtil.toJsonStr(shop),RedisConstants.CACHE_SHOP_TTL, TimeUnit.MINUTES);
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        } finally {
            //写入redis后，要释放互斥锁
            unLock(lockKey);
        }




        //3返回
        return shop;

    }*/

    //根据id查店铺的缓存穿透解决方案
   /* public Shop queryWithPassTrough(Long id){

        //从redis查缓存
        String shopJson = stringRedisTemplate.opsForValue().get(RedisConstants.CACHE_SHOP_KEY + id);
        //判断是否存在
        if (StrUtil.isNotBlank(shopJson)) {
            //1.存在，直接返回
            Shop shop = JSONUtil.toBean(shopJson, Shop.class);
            return shop;
        }
        //判断命中的是否是空值（缓存穿透）
        if (shopJson != null) {
            return null;

        }


        //2.不存在，根据id查询数据库
        Shop shop = getById(id);

        //2.1不存在，返回错误
        if (shop == null) {
            //把空值写入redis(缓存穿透的空值解决办法)
            stringRedisTemplate.opsForValue().set(RedisConstants.CACHE_SHOP_KEY+id,"",RedisConstants.CACHE_NULL_TTL, TimeUnit.MINUTES);

            return null;
        }

        //2.2存在，写入redis
        //过期时间，线程安全问题的兜底方案
        stringRedisTemplate.opsForValue().set(RedisConstants.CACHE_SHOP_KEY+id,JSONUtil.toJsonStr(shop),RedisConstants.CACHE_SHOP_TTL, TimeUnit.MINUTES);
        //3返回
        return shop;

    }
*/


    /*//获取互斥锁方法
    private boolean tryLock(String key){
        Boolean flag = stringRedisTemplate.opsForValue().setIfAbsent(key, "1", 10, TimeUnit.SECONDS);
        return BooleanUtil.isTrue(flag);
    }
    //释放锁
    private void unLock(String key){
        stringRedisTemplate.delete(key);
    }

    //店铺信息和逻辑鬼泣时间
    public void saveShoptoRedis(Long id,Long expireSeconds) throws InterruptedException {
        //1.查询店铺数据
        Shop shop = getById(id);
        //模拟时间延迟时间
        Thread.sleep(200);
        //2.封装逻辑过期时间
        RedisData redisData = new RedisData();
        redisData.setData(shop);
        redisData.setExpireTime(LocalDateTime.now().plusSeconds(expireSeconds));
        //3.写入redis
        stringRedisTemplate.opsForValue().set(RedisConstants.CACHE_SHOP_KEY+id,JSONUtil.toJsonStr(redisData));
        //System.out.println("存入 Redis 的完整 JSON: " + JSONUtil.toJsonStr(redisData));
    }*/

    //更新店铺
    //策略：先更新数据库，事务提交后再刷新缓存（缓存是逻辑过期结构，不能直接删除）
    //如果店铺查询用的穿透和互斥锁的方式，就可以采用原来的先更新数据库，再删除缓存，因为当缓存未命中时，会自动查询数据库->写回缓存
    @Transactional
    @Override
    public Result updata(Shop shop) {
        Long id = shop.getId();
        if(id==null){
            return Result.fail("店铺id不能为空");
        }
        //1.更新数据库
        updateById(shop);

//        //2.删除缓存
//        stringRedisTemplate.delete(RedisConstants.CACHE_SHOP_KEY+ id);



        //2.事务内查出更新后的数据
        Shop updated = getById(id);
        //3.事务提交后再写入缓存，保证缓存里是已提交的数据
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                if (updated != null) {
                    cacheClient.setWIthLogicalExpire(RedisConstants.CACHE_SHOP_KEY + id, updated,
                            RedisConstants.CACHE_SHOP_TTL, TimeUnit.MINUTES);
                }
            }
        });

        return Result.ok();
    }

    @Override
    public Result queryShopByType(Integer typeId, Integer current, Double x, Double y) {
        //1.判断是否根据坐标查询
        if(x==null || y==null){
            // 根据类型分页查询
            Page<Shop> page = query()
                    .eq("type_id", typeId)
                    .page(new Page<>(current, SystemConstants.DEFAULT_PAGE_SIZE));
            // 返回数据
            return Result.ok(page.getRecords());
        }
        //2.计算分页参数
        int from=(current-1)*SystemConstants.DEFAULT_PAGE_SIZE;
        int end=current*SystemConstants.DEFAULT_PAGE_SIZE;
        //3.查询redis，按照距离排序，分页。返回的的结果：shopId，distance
        String key = RedisConstants.SHOP_GEO_KEY+typeId;
        GeoResults<RedisGeoCommands.GeoLocation<String>> results = stringRedisTemplate.opsForGeo()
                .search(
                        key,
                        GeoReference.fromCoordinate(x, y),
                        new Distance(5000),
                        RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs().includeDistance().limit(end)
                );
        //4.解析出店铺
        if(results==null){
            return Result.ok(Collections.emptyList());
        }
        List<GeoResult<RedisGeoCommands.GeoLocation<String>>> list = results.getContent();
        // 如果这一页没有数据，直接返回空列表
        if (list.size() <= from) {
            return Result.ok(Collections.emptyList());
        }
        //截取from-》end的数据
        List<Long> ids=new ArrayList<>(list.size());

        Map<String,Distance> distanceMap=new HashMap<>(list.size());

        list.stream().skip(from).forEach(result ->{
            //获取店铺id
            String shopId = result.getContent().getName();
            ids.add(Long.valueOf(shopId));
            //获取id
            Distance distance = result.getDistance();
            distanceMap.put(shopId,distance);
        });
        //根据ids批量查询shop
        String idsStr = StrUtil.join(",", ids);
        List<Shop> shops = query().in("id", ids).last("ORDER BY FIELD(id," + idsStr + ")").list();
        for (Shop shop : shops) {
            shop.setDistance(distanceMap.get(shop.getId().toString()).getValue());
        }

        //5.返回
        return Result.ok(shops);
    }
}
