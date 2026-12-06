package com.adit.managermuse.model

/** Jenis harness di Manager Muse. */
enum class HarnessType {
    MUSE, HERMES, CUSTOM
}

/** Satu baris harness di daftar. B2.2: status slot Muse jujur — semua
 *  "Belum login" sampai nama akun benar-benar terbaca dari halaman
 *  muse.ai setelah login (lihat MuseWebViewManager.displayNameState).
 *  Status "Sudah login" di B1-B2.1 hanya teks pajangan, sudah dihapus. */
data class Harness(
    val id: String,
    val number: Int,
    val name: String,
    val type: HarnessType,
    val status: String,
    val isOnline: Boolean,
    val initial: String
)

/** Daftar 7 harness sesuai PRD v2.
 *  B2.2 — slot Muse tidak lagi dinamai Voyager/Coco/Hawaw (permintaan
 *  Adit 6 Des): tampil sebagai Muse 1..5, dan namanya berganti otomatis
 *  ke nama panggilan akun Muse yang login di slot itu. */
val HARNESS_LIST = listOf(
    Harness("muse1", 1, "Muse 1", HarnessType.MUSE, "Belum login", false, "1"),
    Harness("muse2", 2, "Muse 2", HarnessType.MUSE, "Belum login", false, "2"),
    Harness("muse3", 3, "Muse 3", HarnessType.MUSE, "Belum login", false, "3"),
    Harness("muse4", 4, "Muse 4", HarnessType.MUSE, "Belum login", false, "4"),
    Harness("muse5", 5, "Muse 5", HarnessType.MUSE, "Belum login", false, "5"),
    Harness("hermes", 6, "Hermes", HarnessType.HERMES, "Belum terhubung", false, "H"),
    Harness("custom", 7, "Custom", HarnessType.CUSTOM, "Belum diatur", false, "C")
)

fun typeLabel(type: HarnessType): String = when (type) {
    HarnessType.MUSE -> "Muse"
    HarnessType.HERMES -> "Hermes"
    HarnessType.CUSTOM -> "LLM sendiri"
}
