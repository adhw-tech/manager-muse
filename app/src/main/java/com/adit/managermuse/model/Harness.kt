package com.adit.managermuse.model

/** Jenis harness di Manager Muse. */
enum class HarnessType {
    MUSE, HERMES, CUSTOM
}

/** Satu baris harness di daftar. Status di B1 masih tampilan sesuai PRD;
 *  status login yang sebenarnya baru diisi di tahap B2-B3. */
data class Harness(
    val id: String,
    val number: Int,
    val name: String,
    val type: HarnessType,
    val status: String,
    val isOnline: Boolean,
    val initial: String
)

/** Daftar 7 harness sesuai PRD v2. */
val HARNESS_LIST = listOf(
    Harness("voyager", 1, "Voyager", HarnessType.MUSE, "Sudah login", true, "V"),
    Harness("coco", 2, "Coco", HarnessType.MUSE, "Sudah login", true, "C"),
    Harness("hawaw", 3, "Hawaw", HarnessType.MUSE, "Menunggu izin Sari", false, "H"),
    Harness("cadangan1", 4, "Cadangan 1", HarnessType.MUSE, "Standby", false, "1"),
    Harness("cadangan2", 5, "Cadangan 2", HarnessType.MUSE, "Standby", false, "2"),
    Harness("hermes", 6, "Hermes", HarnessType.HERMES, "Belum terhubung", false, "H"),
    Harness("custom", 7, "Custom", HarnessType.CUSTOM, "Belum diatur", false, "C")
)

fun typeLabel(type: HarnessType): String = when (type) {
    HarnessType.MUSE -> "Muse"
    HarnessType.HERMES -> "Hermes"
    HarnessType.CUSTOM -> "LLM sendiri"
}
