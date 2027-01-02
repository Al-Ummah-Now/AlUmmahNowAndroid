package net.alummahnow.core.bridge.ads

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** The example of the contract (AlUmmahNow `docs/features/ads.md`), as the server sends it. */
internal const val AD_ID = "adc_0f3c5a7e9b1d4f6082a4c6e8f0b2d4f6"
internal const val AD_JSON = """{
  "id": "$AD_ID",
  "sponsor": { "name": "Dalw Water Trust", "kind": "sponsor" },
  "paidBy": null,
  "headline": "Clean water for 12 villages this winter",
  "body": "Dalw drills and repairs wells, and publishes what each one cost.",
  "image": { "url": "https://images.example/ads/1.jpg", "alt": "A stone well under a wooden roof" },
  "link": { "url": "https://www.dalw.example/wells?from=alummahnow", "domain": "dalw.example" },
  "weight": 1,
  "startsAt": "2027-01-05T05:00:00.000Z",
  "endsAt": "2027-02-05T05:00:00.000Z"
}"""

internal fun answer(vararg ads: String, head: String = """"success":true,"version":1""") = """{$head,"ads":[${ads.joinToString()}]}"""

/** [AD_JSON] with some fields replaced, by their JSON; null takes the field out. */
internal fun adWith(vararg changes: Pair<String, String?>): String {
    val fields: MutableMap<String, JsonElement> = Json.parseToJsonElement(AD_JSON).jsonObject.toMutableMap()
    changes.forEach { (key, value) -> if (value == null) fields.remove(key) else fields[key] = Json.parseToJsonElement(value) }
    return JsonObject(fields).toString()
}

internal fun adNamed(id: String, weight: Int = 1): AdItem = AdReader.read(answer(adWith("id" to "\"$id\"", "weight" to "$weight"))).single()
