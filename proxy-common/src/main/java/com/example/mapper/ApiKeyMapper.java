package com.example.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.pojo.entity.ApiKey;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * @author 19146
 * @since 2026/6/20 21:11
 */
public interface ApiKeyMapper extends BaseMapper<ApiKey> {

    @Select(" select * from ai_api_key where status = 'ACTIVE' ")
    List<ApiKey> selectActiveStatusList();
}