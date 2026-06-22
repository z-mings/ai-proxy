package com.example.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.example.pojo.enums.ApiFormat;
import com.example.pojo.enums.AuthHeaderStyle;
import lombok.Data;

import java.util.Date;

/**
 * @author 19146
 * @since 2026/6/20 21:03
 */
@Data
@TableName("ai_model_route")
public class ModelRoute {
    /**
     * 自增主键
     */
    @TableId(type = IdType.AUTO)
    private Long id;
    /**
     * 模型名
     */
    private String modelName;
    /**
     * 入站格式：OPENAI / ANTHROPIC
     */
    private ApiFormat inboundFormat;
    /**
     * 上游地址baseUrl
     */
    private String baseUrl;
    /**
     * 上游模型名
     */
    private String upModel;
    /**
     * 上游真实 API Key
     */
    private String upstreamApiKey;
    /**
     * 鉴权头样式
     */
    private AuthHeaderStyle authHeaderStyle;
    /**
     * 状态：1：ACTIVE / 0：DISABLED
     */
    private String status;
    /**
     * 创建时间
     */
    private Date createdAt;
    /**
     * 更新时间
     */
    private Date updatedAt;
}