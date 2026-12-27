package com.imooc.order.message;

import com.fasterxml.jackson.core.type.TypeReference;
import com.imooc.product.common.ProductInfoOutput;
import com.imooc.product.utils.JsonUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.Queue;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Created by 廖师兄
 * 2018-02-21 11:01
 */
@Slf4j
@Component
public class ProductInfoReceiver {

    private static final String PRODUCT_STOCK_TEMPLATE = "product_stock_%s";

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @RabbitListener(queuesToDeclare = @Queue("productInfo"))
    public void process(String message) {
        //message => List<ProductInfoOutput>
        List<ProductInfoOutput> productInfoOutputList = (List<ProductInfoOutput>) JsonUtil.fromJson(message,
                new TypeReference<List<ProductInfoOutput>>() {
                });
        // JSON 解析失败（如旧格式的单对象消息）时 JsonUtil 返回 null，直接丢弃，避免 NPE 触发消息无限重投
        if (productInfoOutputList == null) {
            log.warn("从队列【{}】接收到无法解析的消息，已丢弃：{}", "productInfo", message);
            return;
        }
        log.info("从队列【{}】接收到消息：{}", "productInfo", productInfoOutputList);

        //存储到redis中
        for (ProductInfoOutput productInfoOutput : productInfoOutputList) {
            stringRedisTemplate.opsForValue().set(String.format(PRODUCT_STOCK_TEMPLATE, productInfoOutput.getProductId()),
                    String.valueOf(productInfoOutput.getProductStock()));
        }
    }

}
