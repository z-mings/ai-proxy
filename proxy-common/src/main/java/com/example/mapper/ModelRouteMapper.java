package com.example.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.pojo.entity.ModelRoute;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * @author 19146
 * @since 2026/6/20 21:11
 */
public interface ModelRouteMapper extends BaseMapper<ModelRoute> {

    @Select("select * from ai_model_route where status = '1' ")
    List<ModelRoute> selectActiveStatusList();
}