package com.donnydon.podmax.widget

/** How the player widget is laid out at a size in dp. Everything but [BUTTON] has all the controls. */
internal enum class PlayerWidgetLayout {
    /** The cover with a play button on it. */
    BUTTON,

    /** Text with the controls next to it: one row high. */
    ROW,

    /** Text with the controls below it: one row high and too narrow for [ROW], on a home screen with tall rows. */
    STACK,

    /** The cover with the text on it, and the controls and everything else below. */
    CARD;

    companion object {
        fun of(width: Float, height: Float): PlayerWidgetLayout = when {
            width < 132 -> BUTTON
            height >= 130 -> CARD
            width >= 230 || height < 88 -> ROW
            else -> STACK
        }
    }
}

/**
 * What goes where at a size in dp. The cover is only shown behind the text, in the top left corner;
 * the controls are on a panel in its main color. Large text in Android's settings takes the place
 * of other things, so the controls always keep theirs.
 */
internal class PlayerWidgetPlan(
    width: Float,
    height: Float,
    fontScale: Float,
    title: String,
    /** Without the skip buttons there's more room for the text. */
    canSkip: Boolean,
    hasNext: Boolean,
) {
    val layout = PlayerWidgetLayout.of(width, height)

    /** The part with the cover. */
    val pictureWidth: Float
    val pictureHeight: Float

    /** Where the text starts on a card's picture. */
    var textTop = 0f
        private set

    /** The skip buttons, the play button, and the space between them. */
    val button: Float
    val play: Float
    val gap: Float

    /** Between the controls and the edges of their panel, in a [PlayerWidgetLayout.ROW]. */
    val panelSide = if (width >= WIDE_ROW) 8f else 6f

    /** False if there's only room for the controls, with a bit of the cover next to them. */
    val showText: Boolean

    /** In sp. */
    val titleSize: Int
    var titleLines = 1
        private set
    var showDetails = false
        private set
    var showTimes = false
        private set
    var showNext = false
        private set

    private val skips = if (canSkip) 2 else 0

    /** All the controls together. */
    val blockWidth get() = play + skips * (button + gap)

    init {
        val smallLine = SMALL_LINE * fontScale
        when (layout) {
            PlayerWidgetLayout.BUTTON -> {
                button = 0f
                play = 44f
                gap = 0f
                titleSize = 14
                showText = false
                pictureWidth = width
                pictureHeight = height
            }

            PlayerWidgetLayout.ROW -> {
                val wide = width >= WIDE_ROW
                val free = height - LINE - 3
                play = minOf(if (wide) 50f else 44f, free)
                // As wide as in AudiMax, which has a second row of buttons below these if there's room,
                // so the panels line up when the widgets are above each other.
                val most = if (!wide) 40f else if (free >= 64) minOf(free / 2, 44f) else 44f
                button = minOf(most, free, (width - 2 * panelSide - play) / 2)
                gap = if (wide) 5f else 0f
                pictureWidth = width - blockWidth - 2 * panelSide
                pictureHeight = height
                showText = pictureWidth >= 90
                titleSize = if (wide) 14 else 13
                val line = (if (wide) 19f else 17.5f) * fontScale
                val room = height - LINE - 4
                val lines = ((room - smallLine) / line).toInt()
                val onOneLine = title.length * TITLE_CHAR * titleSize / 16 * fontScale <= pictureWidth - 18
                // With little room, the whole title is worth more than the podcast's name.
                showDetails = lines >= 2 || lines == 1 && (wide || onOneLine)
                titleLines = (if (showDetails) lines else (room / line).toInt()).coerceIn(1, if (wide) 2 else 3)
            }

            PlayerWidgetLayout.STACK -> {
                // The controls get what the text leaves; the second line is only there if they keep a good size.
                val free = height - LINE - 8 - 19 * fontScale
                showDetails = free - smallLine >= 40
                play = (if (showDetails) free - smallLine else free).coerceIn(26f, 46f)
                val space = width - 2 * SIDE
                button = minOf(play, 44f, (space - play) / 2)
                gap = ((space - play - 2 * button) / 2).coerceIn(0f, 6f)
                showText = true
                titleSize = 14
                pictureWidth = width
                pictureHeight = height - play - LINE - 2
            }

            PlayerWidgetLayout.CARD -> {
                val space = width - 2 * SIDE
                play = CONTROLS
                button = minOf(CONTROLS, (space - play) / 2)
                gap = ((space - play - 2 * button) / 2).coerceIn(0f, 10f)
                showText = true
                titleSize = 16
                showTimes = (space - blockWidth) / 2 >= 64 * fontScale
                var panel = BAR + CONTROLS + BOTTOM
                var clear = height - panel - TEXT_EDGES - TITLE_LINE * fontScale
                fun fits(needed: Float): Boolean = (clear >= needed).also { if (it) clear -= needed }
                showDetails = fits(smallLine)
                // A second line is only asked for when the title needs it, by a careful guess at its width.
                if (title.length * TITLE_CHAR * fontScale > space && fits(TITLE_LINE * fontScale)) titleLines = 2
                showNext = hasNext && height >= 230 && fits(smallLine + NEXT_TOP)
                if (showNext) panel += smallLine + NEXT_TOP
                pictureWidth = width
                pictureHeight = height - panel
                textTop = clear + TEXT_EDGES - TEXT_BOTTOM
            }
        }
    }

    companion object {
        /** From here a [PlayerWidgetLayout.ROW] has room for more than the title. */
        const val WIDE_ROW = 300f

        /** Heights of the parts, with the space between them. */
        const val SIDE = 14f
        const val BAR = 16f
        const val BOTTOM = 8f
        const val NEXT_TOP = 4f
        const val TEXT_BOTTOM = 6f
        private const val CONTROLS = 48f

        /** For the progress along the bottom edge, in the layouts one row high. */
        private const val LINE = 11f
        private const val TEXT_EDGES = 9f + TEXT_BOTTOM
        private const val TITLE_LINE = 22f
        private const val SMALL_LINE = 16.5f

        /** About the width of a character of the title at 16sp. */
        private const val TITLE_CHAR = 8.5f
    }
}
