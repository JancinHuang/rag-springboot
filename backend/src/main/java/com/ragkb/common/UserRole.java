package com.ragkb.common;

/**
 * Application roles stored in the MySQL `user` table and carried in the JWT role claim.
 */
public enum UserRole {
    USER,
    ADMIN;

    public static boolean isValid(String value) {
        return USER.name().equals(value) || ADMIN.name().equals(value);
    }
}
