package net.wzmn.wrappli.manager

/**
 * What changed in the apps themselves (the shell template), in words for the user. Each app
 * remembers the last note it was built with ([AppRecord.notesSeen]); an update shows only the
 * notes after that.
 *
 * Add a note here whenever a change to the shell is something a user would notice. Numbers only
 * grow; never renumber or remove a note.
 */
object TemplateNotes {
    class Note(val number: Int, val text: String)

    val all = listOf(
        Note(1, "Links to other sites open in a window that shows it is loading, can be pulled to refresh, and opens in the browser at once."),
        Note(2, "Sites with a certificate the phone does not trust: you can choose to always trust that certificate. Certificate authorities you installed are trusted."),
        Note(3, "Videos in full screen can go on in a small floating window, and sound keeps playing with the screen off."),
        Note(4, "Sites whose address moves to or from www (yad2.co.il → www.yad2.co.il) are read as the app's own site, so their name and icon arrive."),
    )

    val latest: Int get() = all.maxOf { it.number }

    /** The notes an app built with note [seen] has not got yet. */
    fun since(seen: Int): List<String> = all.filter { it.number > seen }.map { it.text }
}
