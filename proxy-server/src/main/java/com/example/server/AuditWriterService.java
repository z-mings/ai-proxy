package com.example.server;

import com.example.mapper.AuditEventMapper;
import com.example.pojo.entity.AuditEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * @author 19146
 * @since 2026/6/21 22:33
 */
@Component
@RequiredArgsConstructor
public class AuditWriterService {

    private final AuditEventMapper auditEventMapper;

    public void audit(AuditEvent auditEvent) {
        Thread.startVirtualThread(()->auditEventMapper.insert(auditEvent));
    }
}