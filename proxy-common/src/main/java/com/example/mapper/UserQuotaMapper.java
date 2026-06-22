package com.example.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.mapper.Mapper;
import com.example.pojo.entity.UserQuota;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * @author 19146
 * @since 2026/6/20 21:09
 */
public interface UserQuotaMapper extends BaseMapper<UserQuota> {

    @Select("select * from ai_user_quota")
    List<UserQuota> selectAll();
}