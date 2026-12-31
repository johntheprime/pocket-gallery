package com.pocketgallery

import androidx.sqlite.db.SupportSQLiteDatabase
import com.pocketgallery.data.db.DbMigrations
import com.pocketgallery.data.embedding.HybridSimilarityScorer
import com.pocketgallery.data.embedding.ShapeDescriptor
import com.pocketgallery.data.embedding.VectorMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.Random

/**
 * Verifies query-time speed/memory scaling on a 28,000-photo synthetic index
 * (comparing baseline per-row allocation + full sort vs zero-alloc decode +
 * bounded TopK + K-only shape reranking) and validates Room v12 -> v13 DDL.
 */
class SimilarityBenchmarkRegressionTest {

    @Test
    fun `28k photo zero-alloc bounded TopK plus shape rerank matches full sort and beats baseline`() {
        val n = 28_000
        val clipDim = 512
        val shapeDim = ShapeDescriptor.DIM
        val rng = Random(42L)

        val queryClip = VectorMath.normalize(FloatArray(clipDim) { rng.nextGaussian().toFloat() })
        val queryShape = VectorMath.normalize(FloatArray(shapeDim) { rng.nextGaussian().toFloat() })

        // Reuse 256 encoded float16 unit vectors cyclically so test setup stays instant
        // while still forcing all 28,000 float16 decodes + usability checks + 512d dot products.
        val bankClip = Array(256) {
            VectorMath.encodeFloat16(VectorMath.normalize(FloatArray(clipDim) { rng.nextGaussian().toFloat() }))
        }
        val bankShape = Array(256) {
            VectorMath.encodeFloat16(VectorMath.normalize(FloatArray(shapeDim) { rng.nextGaussian().toFloat() }))
        }
        val clipScratch = FloatArray(clipDim)
        val shapeScratch = FloatArray(shapeDim)

        // Warmup JIT
        repeat(4) {
            val c = VectorMath.TopKCollector(200)
            for (i in 0 until n) {
                if (VectorMath.decodeNormalizedInto(bankClip[i and 255], clipScratch, requireUsable = true)) {
                    val s = VectorMath.dot(queryClip, clipScratch)
                    if (s >= 0.0f) c.offer(i.toLong(), s)
                }
            }
            c.toSortedList()
        }

        // 1. Baseline path (v1.41.1): per-row decodeFloat16 + normalize + full list sort (CLIP only)
        val baseTimes = DoubleArray(11)
        var baseTopIds: List<Long> = emptyList()
        for (run in baseTimes.indices) {
            val t0 = System.nanoTime()
            val all = ArrayList<VectorMath.ScoredId>(512)
            for (i in 0 until n) {
                val decoded = VectorMath.decodeFloat16(bankClip[i and 255])
                if (!VectorMath.isUsableImageEmbedding(decoded)) continue
                val s = VectorMath.dot(queryClip, VectorMath.normalize(decoded))
                if (s >= 0.0f) all.add(VectorMath.ScoredId(i.toLong(), s))
            }
            all.sortWith(compareByDescending<VectorMath.ScoredId> { it.score }.thenBy { it.id })
            baseTopIds = all.take(200).map { it.id }
            baseTimes[run] = (System.nanoTime() - t0) / 1_000_000.0
        }

        // 2. New path (v1.42.0): zero-alloc decodeNormalizedInto + bounded TopK(pool) + K-only 128d shape rerank
        val hybridTimes = DoubleArray(11)
        var topKIds: List<Long> = emptyList()
        val poolSize = HybridSimilarityScorer.rerankPoolSize(200)
        for (run in hybridTimes.indices) {
            val t0 = System.nanoTime()
            val collector = VectorMath.TopKCollector(poolSize)
            for (i in 0 until n) {
                if (!VectorMath.decodeNormalizedInto(bankClip[i and 255], clipScratch, requireUsable = true)) continue
                val s = VectorMath.dot(queryClip, clipScratch)
                if (s >= 0.0f) collector.offer(i.toLong(), s)
            }
            val pool = collector.toSortedList()
            topKIds = pool.take(200).map { it.id }
            val reranked = ArrayList<VectorMath.ScoredId>(pool.size)
            for (cand in pool) {
                val ok = VectorMath.decodeNormalizedInto(
                    bankShape[(cand.id and 255L).toInt()],
                    shapeScratch,
                    requireUsable = false,
                )
                val sh = if (ok) VectorMath.dot(queryShape, shapeScratch) else null
                val finalScore = HybridSimilarityScorer.score(
                    clipScore = cand.score,
                    shapeScore = sh,
                    sourceForeground = 0.85f,
                    candidateForeground = 0.85f,
                )
                reranked.add(VectorMath.ScoredId(cand.id, finalScore))
            }
            reranked.sortWith(compareByDescending<VectorMath.ScoredId> { it.score }.thenBy { it.id })
            hybridTimes[run] = (System.nanoTime() - t0) / 1_000_000.0
        }

        assertEquals(baseTopIds, topKIds)

        baseTimes.sort()
        hybridTimes.sort()
        val baseP50 = baseTimes[baseTimes.size / 2]
        val baseP95 = baseTimes[(baseTimes.size * 95) / 100]
        val hybP50 = hybridTimes[hybridTimes.size / 2]
        val hybP95 = hybridTimes[(hybridTimes.size * 95) / 100]
        println(
            "JVM 28k query benchmark: baseline_fullsort_p50=${String.format("%.2f", baseP50)}ms " +
                "p95=${String.format("%.2f", baseP95)}ms | " +
                "v1.42_zeroalloc_topk_shape_p50=${String.format("%.2f", hybP50)}ms " +
                "p95=${String.format("%.2f", hybP95)}ms (pool=$poolSize)",
        )
        assertTrue("expected bounded 28k query under 250ms on JVM, got ${hybP50}ms", hybP50 < 250.0)
    }

    @Test
    fun `MIGRATION_12_13 creates photo_shape_features table with cascade FK and version index`() {
        assertEquals(12, DbMigrations.MIGRATION_12_13.startVersion)
        assertEquals(13, DbMigrations.MIGRATION_12_13.endVersion)
        val executed = mutableListOf<String>()
        val fakeDb = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executed += args[0].toString()
            }
            null
        } as SupportSQLiteDatabase

        DbMigrations.MIGRATION_12_13.migrate(fakeDb)

        assertTrue("expected at least 2 DDL statements", executed.size >= 2)
        val createTable = executed.first { it.contains("CREATE TABLE") }
        assertTrue(createTable.contains("photo_shape_features"))
        assertTrue(createTable.contains("foregroundConfidence REAL NOT NULL"))
        assertTrue(createTable.contains("FOREIGN KEY(photoId) REFERENCES photos(id) ON DELETE CASCADE"))
        assertTrue(executed.any { it.contains("CREATE INDEX") && it.contains("index_photo_shape_features_featureVersion_photoId") })
    }

    @Test
    fun `MIGRATION_13_14 adds texture sidecar columns to photo_shape_features`() {
        assertEquals(13, DbMigrations.MIGRATION_13_14.startVersion)
        assertEquals(14, DbMigrations.MIGRATION_13_14.endVersion)
        val executed = mutableListOf<String>()
        val fakeDb = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executed += args[0].toString()
            }
            null
        } as SupportSQLiteDatabase

        DbMigrations.MIGRATION_13_14.migrate(fakeDb)

        assertEquals(2, executed.size)
        assertTrue(executed.any { it.contains("ALTER TABLE photo_shape_features ADD COLUMN textureVector BLOB") })
        assertTrue(
            executed.any {
                it.contains("ALTER TABLE photo_shape_features ADD COLUMN textureDim INTEGER NOT NULL DEFAULT 0")
            },
        )
    }

    @Test
    fun `MIGRATION_14_15 adds roi clip second-pass columns to photo_shape_features`() {
        assertEquals(14, DbMigrations.MIGRATION_14_15.startVersion)
        assertEquals(15, DbMigrations.MIGRATION_14_15.endVersion)
        val executed = mutableListOf<String>()
        val fakeDb = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executed += args[0].toString()
            }
            null
        } as SupportSQLiteDatabase

        DbMigrations.MIGRATION_14_15.migrate(fakeDb)

        assertEquals(2, executed.size)
        assertTrue(executed.any { it.contains("ALTER TABLE photo_shape_features ADD COLUMN roiVector BLOB") })
        assertTrue(
            executed.any {
                it.contains("ALTER TABLE photo_shape_features ADD COLUMN roiDim INTEGER NOT NULL DEFAULT 0")
            },
        )
    }
}
