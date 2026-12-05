package com.hmdp.controller;


import cn.hutool.core.util.StrUtil;
import com.hmdp.dto.Result;
import com.hmdp.entity.Shop;
import com.hmdp.service.IShopService;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;
import javax.servlet.http.HttpServletRequest;

/**
 * <p>
 * 前端控制器
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@RestController
@RequestMapping("/shop")
public class ShopController {

    @Resource
    public IShopService shopService;

    /**
     * 根据id查询商铺信息
     * @param id 商铺id
     * @return 商铺详情数据
     */
    @GetMapping("/{id}")
    public Result queryShopById(@PathVariable("id") Long id, HttpServletRequest request) {
        return shopService.queryById(id, resolveClientFingerprint(request));
    }

    /**
     * 新增商铺信息
     * @param shop 商铺数据
     * @return 商铺id
     */
    @PostMapping
    public Result saveShop(@RequestBody Shop shop) {
        return shopService.saveShop(shop);
    }

    /**
     * 更新商铺信息
     * @param shop 商铺数据
     * @return 无
     */
    @PutMapping
    public Result updateShop(@RequestBody Shop shop) {
        return shopService.update(shop);
    }

    /**
     * 根据商铺类型分页查询商铺信息（typeId 为空或 <= 0 表示全部分类）
     */
    @GetMapping("/of/type")
    public Result queryShopByType(
            @RequestParam(value = "typeId", required = false) Integer typeId,
            @RequestParam(value = "current", defaultValue = "1") Integer current,
            @RequestParam(value = "x", required = false) Double x,
            @RequestParam(value = "y", required = false) Double y,
            @RequestParam(value = "sortBy", required = false) String sortBy,
            @RequestParam(value = "distance", required = false) Double distance,
            @RequestParam(value = "minPrice", required = false) Long minPrice,
            @RequestParam(value = "maxPrice", required = false) Long maxPrice
    ) {
        return shopService.queryShopByType(typeId, current, x, y, sortBy, distance, minPrice, maxPrice);
    }

    /**
     * 地图视口矩形范围内商户查询（兼容 Redis 6.2+ GEOSEARCH BYBOX 与低版本 GEORADIUS 退化过滤）
     */
    @GetMapping("/within")
    public Result queryShopWithin(
            @RequestParam("minX") Double minX,
            @RequestParam("maxX") Double maxX,
            @RequestParam("minY") Double minY,
            @RequestParam("maxY") Double maxY,
            @RequestParam(value = "typeId", required = false) Integer typeId,
            @RequestParam(value = "minPrice", required = false) Long minPrice,
            @RequestParam(value = "maxPrice", required = false) Long maxPrice,
            @RequestParam(value = "sortBy", required = false) String sortBy,
            @RequestParam(value = "limit", required = false) Integer limit
    ) {
        return shopService.queryShopWithin(minX, maxX, minY, maxY, typeId, minPrice, maxPrice, sortBy, limit);
    }

    /**
     * 根据商铺名称关键字分页查询商铺信息
     * @param name 商铺名称关键字
     * @param current 页码
     * @return 商铺列表
     */
    @GetMapping("/of/name")
    public Result queryShopByName(
            @RequestParam(value = "name", required = false) String name,
            @RequestParam(value = "current", defaultValue = "1") Integer current
    ) {
        return shopService.queryShopByName(name, current);
    }

    private String resolveClientFingerprint(HttpServletRequest request) {
        if (request == null) {
            return "anonymous";
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (StrUtil.isNotBlank(forwarded)) {
            return forwarded.split(",")[0].trim();
        }
        return StrUtil.blankToDefault(request.getRemoteAddr(), "anonymous");
    }
}
