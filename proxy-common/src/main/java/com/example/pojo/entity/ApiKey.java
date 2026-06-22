package com.example.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.Instant;
import java.util.Date;

/**
 * @author 19146
 * @since 2026/6/20 20:29
 */
@Data
@TableName("ai_api_key")
public class ApiKey {

    /**
     * 自增主键
     */
    @TableId(type = IdType.AUTO)
    private Long id;
    /**
     * 所属人员标识（姓名/工号）
     */
    private String username;
    /**
     * 明文 Key 值
     */
    private String keyValue;
    /**
     * 展示用前缀（前 8 位）
     */
    private String keyPrefix;
    /**
     * 备注名称
     */
    private String remark;
    /**
     * 状态：0:ACTIVE / 1:DISABLED
     */
    private String status;
    /**
     * 过期时间，NULL = 永不过期
     */
    private Date expiresAt;
    /**
     * 最后使用时间
     */
    private Date lastUsedAt;
    /**
     * 创建时间
     */
    private Date createdAt;
    /**
     * 吊销时间
     */
    private Date revokedAt;

    /**
     * 判断 Key 当前是否有效
     * 条件：status=ACTIVE 且 (未设置过期 OR 尚未过期)
     */
    public boolean isValid() {
        return "ACTIVE".equals(status)
                && (expiresAt == null || expiresAt.after(new Date()));
    }
}