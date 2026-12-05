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
        Note(5, "An app whose address is plain http (a device at home, with unencrypted connections allowed) keeps that address and reads its own name and icon."),
        Note(6, "The floating menu button shows on phones set to a right-to-left language (Hebrew, Arabic)."),
        Note(7, "The floating menu button hides while a video is in full screen."),
        Note(8, "Sites can send notifications, also while the app is closed, once you allow them. Wrappli lists them in its Notifications screen."),
        Note(9, "Notifications show the app's own icon in its colour, not a bell."),
        Note(10, "Pinch to zoom works in every app, also on sites that turn it off. \"Text and zoom\" in the menu sets the text size."),
        Note(11, "Reader view: on a page with an article, \"Reader view\" in the menu shows the text alone."),
        Note(12, "Ads and trackers can be blocked (in Wrappli: Ad blocking). Each app can turn it off for its site in its menu."),
        Note(13, "A long press on text selects it, also next to a picture: the picture's menu no longer comes up instead."),
        Note(14, "Selected text can be searched on the web, and sent to other apps (Translate…), as in the browser."),
        Note(15, "Find in page, in the menu: looks for words on the page you are reading, match by match."),
        Note(16, "The app reads its site's name and icon from its start page only, so other pages' titles are no longer offered as a new name."),
        Note(17, "A site whose certificate is not trusted (a device at home) asks what to do also on the app's first page, instead of a black screen: continue this time, or trust that certificate until it expires."),
        Note(18, "Certificates you chose to trust are listed under Site permissions in the menu, with when the site last showed each one and whether it now shows a different one; you can stop trusting one there. A trusted certificate is no longer accepted once it expires."),
        Note(19, "Most settings changed in Wrappli (address on the same site, colors, theme, darkening, background play, permissions, user agent) reach the app without installing it again; only the name, icon, other kinds of links and unencrypted connections still need a reinstall."),
        Note(20, "A Settings screen in each app's menu, with its settings in groups. New: what pulling the page down does (refresh, reader view or nothing). The header bar, the address and ad blocking moved there."),
        Note(21, "The app's Settings also show what you allowed each site and the certificates you trusted (and can forget them), and set text size and zoom."),
        Note(22, "The header bar, pulling down (named for what it does: Pull to refresh or Pull for reader view), ad blocking and desktop site are in the app's menu as quick on/off switches; Wrappli's settings keep the same choice."),
        Note(23, "Stop on Wrappli's Notifications screen no longer blocks the site: it forgets its permission, so the site can ask again and you choose."),
        Note(24, "Wrappli's Notifications screen lists every site that asked to send notifications, and can allow, block or forget each one."),
        Note(25, "In the window over the app (another site), links that open a new window, such as links to a third site, open in that window; they did nothing before."),
        Note(26, "The menu opens over the header bar, with a row of buttons on top (forward, copy link, open in the browser, home page, reload) and a quick button for the app you last shared to. Find in page closes when you go to another page."),
        Note(27, "The app looks for its site's other addresses (t.me for Telegram) in the site's own pages; those whose own file says they belong to the same app are offered in its settings (Links and connections), and once added, their links and the app links they declare (tg:…) open in the app."),
        Note(28, "When Wrappli is not on the phone, Settings in the menu says what that means for the app and offers to get Wrappli."),
        Note(29, "A link to the app's own site (or its other addresses, like t.me) shared to the app asks whether to open it or send it on the site."),
        Note(30, "A link opened from another app while the app is open loads its page afresh, so sites that read it only at start (a tg: link in Telegram Web) open the right chat."),
        Note(31, "Deep links written without // (tg:resolve?domain=… from t.me's button) open like those with it."),
        Note(32, "Sharing to a site that takes shares as a file form (Telegram Web) now reaches it: before, the app only opened."),
        Note(33, "A share that reaches a site while its page is still starting up is handed to it again until the site takes it (Telegram Web lost shares)."),
        Note(34, "Videos embedded from another site (an X post, a YouTube player) get the now-playing card and the floating window too."),
        Note(35, "Tapping a link meant for another app (tg:, spotify:, whatsapp:…) opens that app; before, nothing happened."),
        Note(36, "Long press on a link or picture in the pop-up (another site over the app) shows the same menu as on the app's own pages."),
        Note(37, "Full screen: the app can cover the whole screen, with Android's bars hidden and the floating menu button (Settings → Behavior, or the app's menu)."),
        Note(38, "Notifications of an app whose icon has a white, black or grey background are marked with the logo's own color."),
        Note(39, "Choosing \"approximate\" in Android's location prompt now gives the site an approximate location; before, it counted as a refusal."),
        Note(40, "A site icon that changes with dark mode (Stack Overflow's) is read in its light version: it had come out as a blank white icon."),
        Note(41, "Google Safe Browsing can be turned on per app (Settings → Privacy): a warning before dangerous sites, on phones with Google Play services. Off unless you turn it on."),
        Note(42, "A new screen choice, Full screen with navigation bar: only the status bar is hidden, so the back gesture no longer brings Android's bars back. Also, other apps on the phone no longer offer Wrappli as their push notification service."),
    )

    val latest: Int get() = all.maxOf { it.number }

    /** The notes an app built with note [seen] has not got yet. */
    fun since(seen: Int): List<String> = all.filter { it.number > seen }.map { it.text }
}
