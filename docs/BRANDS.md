# Brands

One codebase builds the apps of several brands (tenants). Contract: wiki `epics/AUN-TENANTS-brands.md`.

- **Viewer (phone, tablet, instant, TV) and Studio:** one build per brand. `./gradlew assembleDebug` is Al Ummah Now;
  `-Paun.brand=<id>` is another brand.
- **Admin:** one app for every brand, with separate sign-in, settings and cache per brand.

The brand is a build property, not a product flavour. A flavour would rename every variant, task and artifact that
`release.yml` uses, and double every `assembleDebug`. Another brand's output goes to `build/brand-<id>/`.

## Where a brand's values are

| File | Holds |
|---|---|
| `brands/brands.json` | ID, name, hosts, links, application IDs, URL schemes. A copy of AlUmmahNow `packages/tenancy/brands.json` at the commit in `brands.lock`. Never edit it here: run `scripts/sync-brands.sh --pin <commit>` |
| `brands/<id>/android.json` | What only Android needs: launcher name, file name and User-Agent words, first theme, window and icon colours, passkey domain, OAuth client IDs (public) |
| `<module>/src/main/brand/values{,-ar}/` | Text that names the brand, for every brand |
| `<module>/src/brand-<id>/res/` | Icon art, TV banner, logo |
| `<app>/src/brand-<id>/play/` | Play listing. Al Ummah Now's stays in `src/main/play/` |

`brands/testbrand/` is a made-up brand. CI builds it once per app, then `scripts/check-brand-apk.py` looks for anything
of Al Ummah Now's in the APKs. Its publish tasks are blocked, and Admin does not list it.

## Write nothing about one brand

`scripts/check-brand-names.py` fails on a brand's name, domain, scheme or app ID in code, resources or build files.

- **Text:** put the string in `src/main/brand/values/` and `values-ar/` with `{brand}`. In Arabic, «في» and other
  separate words go before `{brand}`. For «لـ» use `{brand_li}` («للأمة الآن»), because the prefix changes a name that
  starts with «الـ». The build refuses any other letter joined to `{brand}`: reword, for example «بواسطة {brand}».
- **Code:** `BuildBrand` (`:core-bridge`) or `BuildConfig`. Shared screens that Admin also shows use `brandText()`.
- **Manifests:** `${applicationId}`, `${urlScheme}`, `${webHost}`, `${shortLinkHost}`.

Code packages (`net.alummahnow.*`) are the same in every brand.

## What must never change for Al Ummah Now

Installed apps depend on its application IDs, signing keys, schemes, hosts, OAuth clients and storage names. `BrandsTest`
(build-logic) and `AdminBrandsTest` hold them as literals.

## Admin

`AdminApplication` keeps one `AdminContainer` per brand. Al Ummah Now keeps its storage names; another brand's end in
`_<id>`. `MainActivity.openBrand(id)` locks the brand being left and starts the new one in a fresh task. Alerts carry the
brand in the data key `tenant`; a message without it is Al Ummah Now's, so **the server must send `tenant` for every
other brand**.

**There is no visible brand chooser yet.** Its design is not approved. When it is, the screen lists `AdminBrands.all`
and calls `openBrand`. With one brand in `brands.json` it must not appear.

## Core

The apps pass their hosts to `aun-core` themselves, and each brand is its own app with its own storage. Core releases up
to 0.4.0-rc.22 know nothing of tenants, so they do not refuse another brand's token. AlUmmahNowCore #101 adds that. Once
it is released, raise `aunCore` and change these four calls:

| Where | Now | Then |
|---|---|---|
| `CoreAccountSession` | `AuthManager(config, storage)` | `AuthManager.forTenant(tenant, config, storage)`; the issuer must equal `tenant.authUrl()` |
| `viewer-mobile` `AppContainer.guestClient` | `ApiClient(config, tokens)` | `ApiClient.forTenant(tenant, config, tokens)` |
| `CoreUploadQueue` | `UploadEngine(…)` | `UploadEngine.openForTenant(tenant, …)` |
| `CoreTelemetryService.createOrNull` | `TelemetryClient(config)` | `TelemetryClient.forTenant(tenant, config)` |

`tenant` is `Tenant(TenantConfig(id, auth, api, adminApi, web, shortLinks))` from `BuildConfig`, or from the open
`AdminBrand`. Pass the same paths for every brand: Core moves another brand's under `aun-tenants/<id>/` and leaves Al
Ummah Now's alone. `CoreUploadQueue` also reads its upload folder itself, so it must take that folder from
`tenant.path(…)`. A token of another brand fails with `Unauthorized`, code `wrong_tenant`.

No brand but Al Ummah Now may ship before that change.

## Adding a brand

1. The brand is in AlUmmahNow's tenant registry: `scripts/sync-brands.sh --pin <commit>`.
2. Add `brands/<id>/android.json`, with the OAuth clients registered on the brand's auth server: `viewer`, `tv`, `studio`
   and `admin`, each for production and QA. Redirects are `<scheme>://auth/callback`; TV has none.
3. Add the art (`src/brand-<id>/res` in `design`, `viewer-mobile`, `viewer-tv`, `studio-mobile`) and the Play listings
   (`src/brand-<id>/play`, checked by `checkStoreListings`). The test brand has every file needed.
4. Build it: `./gradlew -Paun.brand=<id> :viewer-mobile:assembleQaDebug`, then `scripts/check-brand-apk.py <apk>`.

Then the owner's part, which no agent does:

1. **Play Console:** create three apps with the brand's application IDs: Viewer, TV and Studio. IDs are permanent. The
   Admin app needs nothing: it is the existing one.
2. **Upload keys:** new ones for the brand, as CI secrets. The build reads `AUN_UPLOAD_<ID>_KEYSTORE_PATH`,
   `_KEYSTORE_PASSWORD`, `_KEY_ALIAS` and `_KEY_PASSWORD` (ID in capitals, `-` as `_`). It never uses Al Ummah Now's keys.
3. **First upload** of each bundle by hand in Play Console, then Play App Signing. Play shows each app's signing
   certificate (SHA-256) after that.
4. **App links and passkeys:** put those fingerprints, with the application IDs, in the `assetlinks.json` of the brand's
   videos, short-link and passkey domains. Links open in the browser until then.
5. **Access for CI:** give the Play service account release and store-listing permission on each new app.
6. **Play forms** for each app: content rating, target audience, ads, data safety, privacy policy and data deletion URLs,
   on the brand's own site. If a different company owns the brand, it needs its own Play developer account.
7. **Push:** a Firebase project or apps with the brand's application IDs, as `google-services.json` CI secrets. Without
   them the apps work with push off.
8. **Play Integrity:** link each app to the Google Cloud project that the brand's videos API verifies with.
9. **Fire TV**, if wanted: an app in the Amazon Appstore.

Last, a change here adds the brand to `release.yml` (its own job and `PLAY_*_READY` variables), and its entries to
`store/play/contact.json`, `content-rating.json` and the data safety forms, which cover Al Ummah Now only.
