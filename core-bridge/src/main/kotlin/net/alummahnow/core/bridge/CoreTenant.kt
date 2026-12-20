package net.alummahnow.core.bridge

import net.alummahnow.core.Tenant
import net.alummahnow.core.TenantConfig

/**
 * The brand as the Core knows it. It sends a token to this brand's hosts only, refuses another brand's (`wrong_tenant`),
 * and keeps the brand's files and keys apart. Al Ummah Now's stay where they are. Each host is an `https://` origin, or a
 * bare name for [shortLinks].
 */
fun coreTenant(id: String, auth: String, api: String, adminApi: String, web: String? = null, shortLinks: String? = null): Tenant =
    Tenant(TenantConfig(id = id, auth = auth, api = api, adminApi = adminApi, web = web, shortLinks = shortLinks))
