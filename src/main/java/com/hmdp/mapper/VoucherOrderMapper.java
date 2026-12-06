package com.hmdp.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.dto.VoucherOrderDTO;
import com.hmdp.entity.VoucherOrder;
import org.apache.ibatis.annotations.Param;

public interface VoucherOrderMapper extends BaseMapper<VoucherOrder> {

    IPage<VoucherOrderDTO> queryMyOrders(
            Page<VoucherOrderDTO> page,
            @Param("userId") Long userId,
            @Param("status") Integer status
    );

    VoucherOrderDTO queryOrderDetailById(@Param("id") Long id);
}
