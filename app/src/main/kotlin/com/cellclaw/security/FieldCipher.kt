package com.cellclaw.security

/**
 * 字段级静态加密接口：记忆、审计、本地资料等落盘前加密，读取时解密。
 * 生产实现为 [KeystoreFieldCipher]；单元测试可注入明文/假实现。
 */
interface FieldCipher {
    fun encrypt(purpose: String, plaintext: String): String
    fun decrypt(purpose: String, stored: String): String
    /** 旧版本明文数据没有加密前缀，用于启动时一次性重加密迁移 */
    fun isEncrypted(stored: String): Boolean = stored.startsWith("enc:")
}
