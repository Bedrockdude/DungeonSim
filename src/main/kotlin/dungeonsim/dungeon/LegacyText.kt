package dungeonsim.dungeon

import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.Style

/**
 * Turns "§a" style text into a properly styled component. Hypixel sends styled components, so a mod calling
 * getString() on them gets clean text; a literal with § codes inside would leave the codes in and break their regexes.
 */
object LegacyText {
    fun of(text: String): MutableComponent {
        val root = Component.empty()
        var style = Style.EMPTY
        val run = StringBuilder()
        fun flush() {
            if (run.isNotEmpty()) { root.append(Component.literal(run.toString()).withStyle(style)); run.clear() }
        }
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '§' && i + 1 < text.length) {
                val f = ChatFormatting.getByCode(text[i + 1])
                if (f != null) {
                    flush()
                    style = when {
                        f == ChatFormatting.RESET -> Style.EMPTY
                        f.isColor -> Style.EMPTY.withColor(f) // a colour resets bold/italic etc., like 1.8
                        else -> style.applyFormat(f)
                    }
                    i += 2
                    continue
                }
            }
            run.append(c)
            i++
        }
        flush()
        return root
    }
}
