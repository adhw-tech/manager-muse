package com.adit.managermuse.claudeweb

/** Alamat halaman resmi Muse yang dibuka di WebView tiap slot.
 *  Diambil dari PRD/arsitektur ("halaman resmi muse.ai"). */
const val MUSE_WEB_URL = "https://muse.ai"

/** Nama profil WebView tetap per slot, sesuai arsitektur.
 *  Profil inilah yang memisahkan cookie, penyimpanan lokal, dan cache
 *  tiap slot, jadi login satu slot tidak bisa menimpa slot lain.
 *
 *  B2.2 — slot diganti nama jadi Muse 1..5 (permintaan Adit 6 Des):
 *  profil ikut diganti jadi muse1..muse5. Aman diganti karena belum ada
 *  login sungguhan di slot mana pun (status "Sudah login" di B1-B2.1
 *  hanya teks pajangan); profil lama voyager/coco/hawaw/cadangan1/
 *  cadangan2 tidak dipakai lagi dan tidak dibawa datanya. */
fun profileNameForSlot(slotId: String): String = when (slotId) {
    "muse1" -> "muse1"
    "muse2" -> "muse2"
    "muse3" -> "muse3"
    "muse4" -> "muse4"
    "muse5" -> "muse5"
    else -> throw IllegalArgumentException("Slot Muse tidak dikenal: $slotId")
}

/** Lima slot Muse yang memakai WebView. */
val MUSE_SLOT_IDS = setOf("muse1", "muse2", "muse3", "muse4", "muse5")
