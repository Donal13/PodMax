package com.donnydon.podmax.data.search

import java.util.Locale

/** The categories of Apple's directory that have their own chart. */
enum class Category(val id: Int, val label: String) {
    ARTS(1301, "Arts"),
    BOOKS(1482, "Books"),
    BUSINESS(1321, "Business"),
    COMEDY(1303, "Comedy"),
    EDUCATION(1304, "Education"),
    FICTION(1483, "Fiction"),
    GOVERNMENT(1511, "Government"),
    HEALTH(1512, "Health & Fitness"),
    HISTORY(1487, "History"),
    KIDS(1305, "Kids & Family"),
    LEISURE(1502, "Leisure"),
    MUSIC(1310, "Music"),
    NEWS(1489, "News"),
    RELIGION(1314, "Religion & Spirituality"),
    SCIENCE(1533, "Science"),
    SOCIETY(1324, "Society & Culture"),
    SPORTS(1545, "Sports"),
    TECHNOLOGY(1318, "Technology"),
    TRUE_CRIME(1488, "True Crime"),
    TV(1309, "TV & Film"),
}

/** Countries whose charts Apple publishes (checked December 2026); asking for others is an error. */
object Countries {
    private const val FALLBACK = "us"

    val all: List<String> = (
        "ae af ag ai al am ao ar at au az ba bb bd be bf bg bh bj bm bn bo br bs bt bw by bz ca cd cg ch ci cl cm cn " +
            "co cr cv cy cz de dk dm do dz ec ee eg es et fi fj fm fr ga gb gd ge gh gm gn gr gt gw gy hk hn hr hu id " +
            "ie il in iq is it jm jo jp ke kg kh kn kr kw ky kz la lb lc lk lr lt lu lv ly ma md me mg mk ml mm mn mo " +
            "mr ms mt mu mv mw mx my mz na ne ng ni nl no np nr nz om pa pe pg ph pk pl pt pw py qa ro rs ru rw sa sb " +
            "sc se sg si sk sl sn sr st sv sz tc td th tj tm tn to tr tt tw tz ua ug us uy uz vc ve vg vn vu xk ye za " +
            "zm zw"
        ).split(' ')

    /** The country to use: the listener's [choice], else the phone's region, else the US. */
    fun resolve(choice: String?, phoneRegion: String = Locale.getDefault().country): String =
        listOfNotNull(choice, phoneRegion).map { it.lowercase(Locale.ROOT) }.firstOrNull { it in all } ?: FALLBACK

    fun name(code: String): String = Locale("", code.uppercase(Locale.ROOT)).displayCountry
}
