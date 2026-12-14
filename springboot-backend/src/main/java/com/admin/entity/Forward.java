package com.admin.entity;

import java.io.Serializable;
import java.util.List;

import com.admin.common.dto.ForwardPortDto;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * <p>
 * 
 * </p>
 *
 * @author QAQ
 * @since 2025-06-03
 */
@Data
@EqualsAndHashCode(callSuper = false)
@TableName(autoResultMap = true)
public class Forward extends BaseEntity{

    private static final long serialVersionUID = 1L;

    private Integer userId;

    private String userName;

    private String name;

    private Integer tunnelId;

    private String remoteAddr;

    private String strategy;

    /**
     * 0=普通端口转发, 1=代理中转(SOCKS5/HTTP)
     */
    private Integer forwardType;

    /**
     * 入口代理协议: auto / socks5 / http
     */
    private String inProtocol;

    @TableField(updateStrategy = FieldStrategy.IGNORED)
    private String inUser;

    @TableField(updateStrategy = FieldStrategy.IGNORED)
    private String inPass;

    private Long inFlow;

    private Long outFlow;

    private Integer inx;
}
