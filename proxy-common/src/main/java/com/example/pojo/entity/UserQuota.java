package com.example.pojo.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

/**
 * @author 19146
 * @since 2026/6/20 21:07
 */
@Data
@TableName("ai_user_quota")
public class UserQuota {
    /**
     * 人员标识
     */
    private String username;
    /**
     * 日配额上限 (token)，负数（默认-1） = 不限制
     */
    private Long dailyLimit;
    /**
     * 月配额上限 (token)，负数（默认-1） = 不限制
     */
    private Long monthlyLimit;
    /**
     * 创建时间
     */
    private Date createdAt;
    /**
     * 最后更新时间
     */
    private Data updatedAt;
}