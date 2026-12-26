package cn.railalert

import android.content.Context
import com.google.gson.JsonParser
import java.time.Instant
import java.time.ZoneId
import kotlin.math.*

/** Optional offline ridge model. Missing or invalid weights always mean no correction. */
internal class EtaResidualModel private constructor(
    private val weights: DoubleArray,
    private val maxCorrectionSeconds: Double,
    private val minCorrectionSeconds: Double
) {
    fun correction(event: TrainEvent, now: Double): Double {
        val eta = event.estimatedArrivalTime ?: return 0.0
        if (event.arrivalObserved || event.dataSource != "余票网推算" || !eta.isFinite()) return 0.0
        val plannedDelay = event.modelDelaySeconds ?: return 0.0
        val targetEta = event.modelTargetArrivalTime ?: return 0.0
        val lead = targetEta - now
        if (!lead.isFinite() || lead <= 0) return 0.0
        val hour = Instant.ofEpochSecond(now.toLong()).atZone(ZoneId.of("Asia/Shanghai")).let {
            it.hour + it.minute / 60.0 + it.second / 3600.0
        }
        val prefix = event.train.trainNumber.firstOrNull()?.uppercaseChar()
        val x = doubleArrayOf(1.0, plannedDelay / 600.0, lead / 600.0,
            sin(2 * PI * hour / 24), cos(2 * PI * hour / 24),
            if (prefix != null && prefix in "GCD") 1.0 else 0.0,
            if (prefix != null && prefix in "ZTKVNY") 1.0 else 0.0)
        val correction = weights.indices.sumOf { weights[it] * x[it] }
            .coerceIn(-maxCorrectionSeconds, maxCorrectionSeconds)
        if (abs(correction) < minCorrectionSeconds) return 0.0
        return correction * event.modelSectionFraction.coerceIn(0.0, 1.0)
    }

    companion object {
        fun load(context: Context): EtaResidualModel? = runCatching {
            context.assets.open("eta_residual_model.json").bufferedReader().use { reader ->
                val root = JsonParser.parseReader(reader).asJsonObject
                require(root.get("schema").asInt == 1)
                val names = root.getAsJsonArray("feature_names").map { it.asString }
                require(names == listOf("bias", "delay_10min", "lead_10min", "hour_sin", "hour_cos",
                    "high_speed_prefix", "conventional_prefix"))
                val weights = root.getAsJsonArray("weights").map { it.asDouble }.toDoubleArray()
                require(weights.size == names.size && weights.all(Double::isFinite))
                val limit = root.get("max_correction_s").asDouble
                require(limit.isFinite() && limit in 1.0..900.0)
                val minimum = root.get("min_correction_s").asDouble
                require(minimum.isFinite() && minimum in 0.0..limit)
                require(root.get("holdout_runs").asInt >= 4)
                require(root.get("runs").asInt >= 8)
                require(root.get("corrected_mae_s").asDouble < root.get("baseline_mae_s").asDouble)
                EtaResidualModel(weights, limit, minimum)
            }
        }.getOrNull()
    }
}
