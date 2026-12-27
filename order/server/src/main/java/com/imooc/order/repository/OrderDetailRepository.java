package com.imooc.order.repository;

import com.imooc.order.dataobject.OrderDetail;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * Created by 廖师兄
 * 2017-12-10 16:12
 */
public interface OrderDetailRepository extends JpaRepository<OrderDetail, String> {

    /**
     * 按订单 id 查询订单详情（派生查询：where order_id = ?）。
     */
    List<OrderDetail> findByOrderId(String orderId);
}
