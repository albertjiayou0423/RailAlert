package cn.railalert

import android.content.Context
import com.google.gson.JsonParser
import java.time.Instant
import java.time.ZoneId
import kotlin.math.*

/** Optional offline ridge model. Missing or invalid weights always mean no correction. */
internal class EtaResidualModel private constructor(
    private val weights: DoubleArray,
    private val maxCorrectionSeconds: Double
) {
    fun correction(event: TrainEvent, now: Double): Double {
        val eta = event.estimatedArrivalTime ?: return 0.0
        val distance = event.remainingDistance ?: return 0.0
        val speed = event.train.speedMetersPerSecond
        if (!eta.isFinite() || !distance.isFinite() || !speed.isFinite() || distance < 0 || speed < 0) return 0.0
        val plannedDelay = if (event.planned?.isFinite() == true) eta - event.planned else 0.0
        val hour = Instant.ofEpochSecond(now.toLong()).atZone(ZoneId.of("Asia/Shanghai")).let {
            it.hour + it.minute / 60.0 + it.second / 3600.0
        }
        val x = doubleArrayOf(1.0, distance / 10000.0, speed / 50.0,
            plannedDelay / 600.0, (eta - now) / 600.0,
            sin(2 * PI * hour / 24), cos(2 * PI * hour / 24))
        return weights.indices.sumOf { weights[it] * x[it] }
            .coerceIn(-maxCorrectionSeconds, maxCorrectionSeconds)
    }

    companion object {
        fun load(context: Context): EtaResidualModel? = runCatching {
            context.assets.open("eta_residual_model.json").bufferedReader().use { reader ->
                val root = JsonParser.parseReader(reader).asJsonObject
                require(root.get("schema").asInt == 1)
                val names = root.getAsJsonArray("feature_names").map { it.asString }
                require(names == listOf("bias", "distance_10km", "speed_50mps", "delay_10min",
                    "lead_10min", "hour_sin", "hour_cos"))
                val weights = root.getAsJsonArray("weights").map { it.asDouble }.toDoubleArray()
                require(weights.size == names.size && weights.all(Double::isFinite))
                val limit = root.get("max_correction_s").asDouble
                require(limit.isFinite() && limit in 1.0..900.0)
                require(root.get("holdout_runs").asInt >= 4)
                require(root.get("runs").asInt >= 8)
                require(root.get("corrected_mae_s").asDouble < root.get("baseline_mae_s").asDouble)
                EtaResidualModel(weights, limit)
            }
        }.getOrNull()
    }
}
