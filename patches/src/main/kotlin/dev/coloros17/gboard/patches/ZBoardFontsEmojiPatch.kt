package dev.coloros17.gboard.patches

import app.morphe.patcher.patch.patch

@Suppress("unused")
val zBoardFontsEmojiPatch = patch(
    name = "Z-Board Fonts & Emoji Packs",
    description = "Offline SAF .ttf/.otf font and emoji pack manager (ZBoardPackManager) for custom keycap fonts and emoji styles in Z-Board's picker/grid/popups (non-root Android renders sent messages with system NotoColorEmoji.ttf). Note: keycap/emoji-grid typeface hook targets are PENDING verification against a clean Gboard 18.8.3 XAPK.",
    default = true,
) {
    compatibleWith(Constants.COMPATIBILITY_GBOARD)

    extendWith("extensions/coloros17-gboard.mpe")

    execute {
        // ZBoardPackManager is bundled inside extensions/coloros17-gboard.mpe.
        // Direct keycap/emoji-grid typeface injection awaits a clean Gboard 18.8.3 reference XAPK.
    }
}
