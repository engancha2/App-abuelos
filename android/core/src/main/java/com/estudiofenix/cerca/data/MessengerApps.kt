package com.estudiofenix.cerca.data

/**
 * Las apps de videollamada y mensajes que conocemos, con su nombre y sus paquetes (para saber si la tiene). Las de
 * siempre (whatsapp, meet…) tienen su clave; las demás van como «app:<paquete>», igual que cualquier otra app suya:
 * su móvil busca en la agenda las videollamadas y chats que haya apuntado cada una, sea cual sea.
 * Las usan la familia (Ajustes → Botones) y su propio móvil (menú de la familia → Personalizar).
 */
object MessengerApps {
    class Known(val key: String, val name: String, val packages: List<String>)

    val KNOWN = listOf(
        Known("whatsapp", "WhatsApp", listOf("com.whatsapp", "com.whatsapp.w4b")),
        Known("meet", "Google Meet", listOf("com.google.android.apps.tachyon")),
        Known("telegram", "Telegram", listOf("org.telegram.messenger", "org.telegram.messenger.web")),
        Known("signal", "Signal", listOf("org.thoughtcrime.securesms")),
        Known("viber", "Viber", listOf("com.viber.voip")),
        Known("app:com.facebook.orca", "Messenger", listOf("com.facebook.orca")),
        Known("app:com.tencent.mm", "WeChat", listOf("com.tencent.mm")),
        Known("app:com.tencent.mobileqq", "QQ", listOf("com.tencent.mobileqq")),
        Known("app:jp.naver.line.android", "LINE", listOf("jp.naver.line.android")),
        Known("app:com.imo.android.imoim", "imo", listOf("com.imo.android.imoim")),
        Known("app:im.thebot.messenger", "Botim", listOf("im.thebot.messenger")),
        Known("app:com.kakao.talk", "KakaoTalk", listOf("com.kakao.talk")),
        Known("app:com.zing.zalo", "Zalo", listOf("com.zing.zalo")),
        Known("app:ch.threema.app", "Threema", listOf("ch.threema.app")),
        Known("app:im.vector.app", "Element", listOf("im.vector.app")),
        Known("app:org.thunderdog.challegram", "Telegram X", listOf("org.thunderdog.challegram")),
        Known("app:com.google.android.apps.dynamite", "Google Chat", listOf("com.google.android.apps.dynamite")),
        Known("app:com.discord", "Discord", listOf("com.discord")),
        Known("app:com.instagram.android", "Instagram", listOf("com.instagram.android")),
        Known("app:com.snapchat.android", "Snapchat", listOf("com.snapchat.android")),
        Known("app:us.zoom.videomeetings", "Zoom", listOf("us.zoom.videomeetings")),
        Known("app:com.microsoft.teams", "Teams", listOf("com.microsoft.teams")),
    )

    /** Solo para videollamadas (no tienen chats con una persona por su número). */
    val VIDEO_ONLY = setOf("meet", "app:us.zoom.videomeetings", "app:com.microsoft.teams")
    val NAMES: Map<String, String> = KNOWN.associate { it.key to it.name }
    val PACKAGES: Map<String, List<String>> = KNOWN.associate { it.key to it.packages }

    /** Las de mensajería salen las primeras al elegir una app: son las que más se ponen. */
    val POPULAR: List<String> = KNOWN.flatMap { it.packages }

    /** La clave de una app de su móvil: la de siempre si es una conocida (whatsapp, telegram…); si no, «app:<paquete>». */
    fun keyFor(pkg: String): String = KNOWN.firstOrNull { pkg in it.packages }?.key ?: "app:$pkg"

    /** Los paquetes de una clave: los de una conocida o el de «app:<paquete>». */
    fun packagesOf(key: String): List<String> = PACKAGES[key] ?: listOf(key.removePrefix("app:"))

    /**
     * Qué apps ofrecer: las conocidas que tiene en su móvil ([installed]), más la elegida aunque no la tenga. Si no se
     * sabe qué tiene ([known] false: su móvil aún no ha mandado su lista), las de siempre.
     */
    fun options(video: Boolean, selected: String, known: Boolean, installed: (String) -> Boolean): List<String> {
        val candidates = KNOWN.map { it.key }.filter { video || it !in VIDEO_ONLY }
        val base = if (!known) (if (video) UiConfig.VIDEO_APPS else UiConfig.CHAT_APPS)
        else candidates.filter { k -> PACKAGES.getValue(k).any(installed) }
        return (base + listOfNotNull(selected.takeIf { it in candidates })).distinct()
    }
}

/** Lo mismo con [i] movido [delta] puestos (arriba −1, abajo +1); si se sale, igual. */
fun <T> List<T>.moved(i: Int, delta: Int): List<T> {
    val j = i + delta
    if (i !in indices || j !in indices) return this
    return toMutableList().apply { add(j, removeAt(i)) }
}
