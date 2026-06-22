package com.example.utils;

import lombok.experimental.UtilityClass;

import java.util.UUID;

/**
 * @author 19146
 * @since 2026/6/20 22:50
 */
@UtilityClass
public class IdUtil {

    public String generateId(){
        return UUID.randomUUID().toString().replace("-", "");
    }

    public String generateId(String prefix){
        return prefix + generateId();
    }
}