package com.adit.managermuse.claudeweb

/** Alamat halaman resmi Muse yang dibuka di WebView tiap slot.
 *  Diambil dari PRD/arsitektur ("halaman resmi muse.ai"). */
const val MUSE_WEB_URL = "https://muse.ai"

/** Nama profil WebView tetap per slot, sesuai arsitektur.
 *  Profil inilah yang memisahkan cookie, penyimpanan lokal, dan cache
 *  tiap slot, jadi login satu slot tidak bisa menimpa slot lain. */
fun profileNameForSlot(slotId: String): String = when (slotId) {
    "voyager" -> "voyager"
    "coco" -> "coco"
    "hawaw" -> "hawaw"
    "cadangan1" -> "cadangan1"
    "cadangan2" -> "cadangan2"
    else -> throw IllegalArgumentException("Slot Muse tidak dikenal: $slotId")
}

/** Lima slot Muse yang memakai WebView. */
val MUSE_SLOT_IDS = setOf("voyager", "coco", "hawaw", "cadangan1", "cadangan2")
