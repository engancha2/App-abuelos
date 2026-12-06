package com.estudiofenix.cerca.data

import java.util.Locale

/**
 * Los países: su prefijo de teléfono y su número de emergencias. El país lo elige quien instala Grandpa (viene marcado
 * el de su tarjeta SIM) y la familia lo puede cambiar; de él salen el número del SOS, el prefijo para WhatsApp y qué
 * llamadas son del extranjero. Los nombres los pone el idioma del móvil (Locale).
 *
 * "ES:34" = España, +34, emergencias 112 (el de casi todo el mundo: cualquier móvil lo pasa a las emergencias del país).
 * "US:1:911" = con su propio número de emergencias. La misma lista, idéntica, en server/src/countries.js
 * (server/test/countries.test.js comprueba que no se separen).
 */
object Countries {
    private const val TABLE = """
AD:376 AL:355 AT:43 AX:358 BA:387 BE:32 BG:359 BY:375 CH:41 CY:357 CZ:420 DE:49 DK:45 EE:372 ES:34 FI:358 FO:298 FR:33
GB:44:999 GG:44:999 GI:350 GR:30 HR:385 HU:36 IE:353 IM:44:999 IS:354 IT:39 JE:44:999 LI:423 LT:370 LU:352 LV:371 MC:377
MD:373 ME:382 MK:389 MT:356 NL:31 NO:47 PL:48 PT:351 RO:40 RS:381 RU:7 SE:46 SI:386 SK:421 SM:378 UA:380 VA:39 XK:383
AM:374 AZ:994 GE:995 KZ:7 KG:996 TJ:992 TM:993 UZ:998
AE:971:999 BH:973:999 IL:972:101 IQ:964 IR:98 JO:962 KW:965 LB:961 OM:968 PS:970 QA:974:999 SA:966:997 SY:963 TR:90 YE:967
AF:93 BD:880:999 BN:673 BT:975 CN:86:120 HK:852:999 ID:62 IN:91 JP:81:119 KH:855 KP:850 KR:82:119 LA:856 LK:94 MM:95
MN:976 MO:853 MV:960 MY:60:999 NP:977 PH:63:911 PK:92:1122 SG:65:995 TH:66:1669 TL:670 TW:886:119 VN:84:115
AU:61:000 FJ:679 FM:691 KI:686 MH:692 NC:687 NR:674 NZ:64:111 PF:689 PG:675 PW:680 SB:677 TO:676 TV:688 VU:678 WS:685
CK:682 NU:683 WF:681 TK:690 NF:672
US:1:911 CA:1:911 PR:1:911 DO:1:911 JM:1:911 TT:1:911 BS:1:911 BB:1:911 AG:1:911 DM:1:911 GD:1:911 KN:1:911 LC:1:911
VC:1:911 BM:1:911 KY:1:911 VG:1:911 VI:1:911 TC:1:911 AI:1:911 MS:1:911 SX:1:911 GU:1:911 MP:1:911 AS:1:911
AR:54:911 BO:591:110 BR:55:192 BZ:501:911 CL:56:131 CO:57:123 CR:506:911 CU:53 EC:593:911 SV:503:911 GF:594 GP:590
GT:502 GY:592 HN:504:911 HT:509 MQ:596 MX:52:911 NI:505 PA:507:911 PE:51:105 PY:595:911 SR:597 UY:598:911 VE:58:911
AW:297 CW:599 BQ:599 FK:500 PM:508 BL:590 MF:590 GL:299
DZ:213 AO:244 BJ:229 BW:267 BF:226 BI:257 CV:238 CM:237 CF:236 TD:235 KM:269 CG:242 CD:243 CI:225 DJ:253 EG:20:123
GQ:240 ER:291 SZ:268 ET:251 GA:241 GM:220 GH:233 GN:224 GW:245 KE:254 LS:266 LR:231 LY:218 MG:261 MW:265 ML:223
MR:222 MU:230 YT:262 MA:212 MZ:258 NA:264 NE:227 NG:234 RE:262 RW:250 SH:290 ST:239 SN:221 SC:248 SL:232 SO:252
ZA:27 SS:211 SD:249 TZ:255 TG:228 TN:216 UG:256 EH:212 ZM:260 ZW:263
"""

    data class Country(val code: String, val dial: String, val sos: String) {
        /** "México", "Mexico"…: en el idioma del móvil. */
        fun name(locale: Locale = Locale.getDefault()): String = Locale("", code).getDisplayCountry(locale).ifEmpty { code }
    }

    val all: Map<String, Country> = TABLE.trim().split(Regex("\\s+")).associate { e ->
        val parts = e.split(":")
        parts[0] to Country(parts[0], parts[1], parts.getOrElse(2) { "112" })
    }

    /** El país de ese código ("es", "ES"); null si no está en la lista. */
    fun of(code: String?): Country? = code?.uppercase()?.let { all[it] }

    /** Todos, ordenados por su nombre en el idioma del móvil (para elegir uno). */
    fun sorted(locale: Locale = Locale.getDefault()): List<Country> = all.values.sortedBy { it.name(locale).lowercase(locale) }
}
