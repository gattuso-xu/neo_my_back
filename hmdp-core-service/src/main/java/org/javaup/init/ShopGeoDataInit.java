package org.javaup.init;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.javaup.entity.Shop;
import org.javaup.service.IShopService;
import org.javaup.utils.RedisConstants;
import org.springframework.core.annotation.Order;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 启动时把商铺坐标写入Redis GEO，供"附近商铺"按距离查询使用。
 */
@Slf4j
@Order(4)
@Component
public class ShopGeoDataInit {

    @Resource
    private IShopService shopService;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @PostConstruct
    public void init() {
        List<Shop> shopList = shopService.lambdaQuery()
                .isNotNull(Shop::getX)
                .isNotNull(Shop::getY)
                .list();
        if (shopList.isEmpty()) {
            log.info("没有可写入GEO的商铺坐标");
            return;
        }
        Map<Long, List<Shop>> shopGroup = shopList.stream()
                .collect(Collectors.groupingBy(Shop::getTypeId));
        shopGroup.forEach((typeId, shops) -> {
            String key = RedisConstants.SHOP_GEO_KEY + typeId;
            stringRedisTemplate.delete(key);
            shops.forEach(shop -> stringRedisTemplate.opsForGeo().add(
                    key, new Point(shop.getX(), shop.getY()), shop.getId().toString()));
            log.info("GEO数据加载完成，typeId={}，店铺数={}", typeId, shops.size());
        });
    }
}
