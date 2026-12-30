package com.aetheria.aura

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The router decides in code whether a message is a device command or conversation.
 * Plain conversation must never reach the action path, so the model cannot invent
 * an action for "hi" or a question.
 */
class CommandRouterTest {

    private fun local(raw: String): RoutedCommand.Local? =
        (CommandRouter.route(raw) as? RoutedCommand.Local)

    private fun kind(raw: String): RoutedCommand.Local.Kind? = local(raw)?.kind

    @Test
    fun plainGreetingIsChat() {
        assertTrue(CommandRouter.route("hi") is RoutedCommand.Chat)
        assertTrue(CommandRouter.route("hello") is RoutedCommand.Chat)
        assertTrue(CommandRouter.route("hey") is RoutedCommand.Chat)
    }

    @Test
    fun questionsAreChat() {
        assertTrue(CommandRouter.route("what is the capital of France") is RoutedCommand.Chat)
        assertTrue(CommandRouter.route("can you see me") is RoutedCommand.Chat)
        assertTrue(CommandRouter.route("who are you") is RoutedCommand.Chat)
    }

    @Test
    fun openAppIsRoutedToCode() {
        assertEquals(RoutedCommand.Local.Kind.OPEN_APP, kind("open camera"))
        assertEquals(RoutedCommand.Local.Kind.OPEN_APP, kind("open maps"))
        assertEquals(RoutedCommand.Local.Kind.OPEN_APP, kind("open Google Maps"))
        assertEquals(RoutedCommand.Local.Kind.OPEN_APP, kind("launch settings"))
        assertEquals("camera", local("open camera")?.target)
    }

    @Test
    fun urlIsRoutedToCode() {
        assertEquals(RoutedCommand.Local.Kind.OPEN_URL, kind("open example.com"))
        assertEquals(RoutedCommand.Local.Kind.OPEN_URL, kind("go to google.com"))
        assertEquals(RoutedCommand.Local.Kind.OPEN_URL, kind("visit wikipedia.org"))
    }

    @Test
    fun textIsRoutedToCode() {
        assertEquals(RoutedCommand.Local.Kind.SMS, kind("text Alice"))
        assertEquals(RoutedCommand.Local.Kind.SMS, kind("send a text to Alice"))
        assertEquals("Alice", local("text Alice")?.target)
    }

    @Test
    fun textWithBodyCarriesBoth() {
        // With an explicit "and say" keyword the contact and body are split here.
        val r = local("text Alice and say what to say")
        assertEquals(RoutedCommand.Local.Kind.SMS, r?.kind)
        assertEquals("Alice", r?.target)
        assertEquals("what to say", r?.body)
    }

    @Test
    fun textWithoutKeywordKeepsWholeRest() {
        // Without a keyword the contact/body split needs the contacts list, so it is
        // done at run time (Commands.smsOrAsk). The router only marks it as SMS.
        val r = local("text Alice what to say")
        assertEquals(RoutedCommand.Local.Kind.SMS, r?.kind)
        assertEquals("Alice what to say", r?.target)
        assertEquals(null, r?.body)
    }

    @Test
    fun callIsRoutedToCode() {
        assertEquals(RoutedCommand.Local.Kind.CALL, kind("call Alice"))
        assertEquals("Alice", local("call Alice")?.target)
    }

    @Test
    fun callMeTonyIsNeverDialCommand() {
        assertTrue(CommandRouter.route("call me Tony") is RoutedCommand.Chat)
        assertTrue(CommandRouter.route("Call me Tony") is RoutedCommand.Chat)
        assertTrue(CommandRouter.route("call me later") is RoutedCommand.Chat)
        assertEquals(RoutedCommand.Local.Kind.CALL, kind("call Tony"))
    }

    @Test
    fun greetingPrefixIsStripped() {
        assertEquals(RoutedCommand.Local.Kind.OPEN_APP, kind("aura open camera"))
        assertEquals(RoutedCommand.Local.Kind.OPEN_APP, kind("eve open camera"))
        assertEquals(RoutedCommand.Local.Kind.OPEN_APP, kind("hey eve open camera"))
    }

    @Test
    fun emptyIsChat() {
        assertTrue(CommandRouter.route("") is RoutedCommand.Chat)
        assertTrue(CommandRouter.route("   ") is RoutedCommand.Chat)
    }

    @Test
    fun flashlightPhrasings() {
        assertEquals(RoutedCommand.Local.Kind.FLASHLIGHT, kind("turn on flashlight"))
        assertEquals("on", local("turn on flashlight")?.target)
        assertEquals(RoutedCommand.Local.Kind.FLASHLIGHT, kind("turn off the torch"))
        assertEquals("off", local("turn off the torch")?.target)
        assertEquals(RoutedCommand.Local.Kind.FLASHLIGHT, kind("flashlight on"))
        assertEquals(RoutedCommand.Local.Kind.FLASHLIGHT, kind("torch off"))
    }

    @Test
    fun dndPhrasings() {
        assertEquals(RoutedCommand.Local.Kind.DND, kind("turn on do not disturb"))
        assertEquals("on", local("turn on do not disturb")?.target)
        assertEquals(RoutedCommand.Local.Kind.DND, kind("dnd off"))
        assertEquals("off", local("dnd off")?.target)
        assertEquals(RoutedCommand.Local.Kind.DND, kind("silence the phone"))
        assertEquals("on", local("silence the phone")?.target)
        assertEquals(RoutedCommand.Local.Kind.DND, kind("unsilence"))
        assertEquals("off", local("unsilence")?.target)
    }

    @Test
    fun volumePhrasings() {
        assertEquals(RoutedCommand.Local.Kind.VOLUME, kind("volume up"))
        assertEquals("up", local("volume up")?.target)
        assertEquals(RoutedCommand.Local.Kind.VOLUME, kind("volume down"))
        assertEquals("down", local("volume down")?.target)
        assertEquals(RoutedCommand.Local.Kind.VOLUME, kind("louder"))
        assertEquals("up", local("louder")?.target)
        assertEquals(RoutedCommand.Local.Kind.VOLUME, kind("quieter"))
        assertEquals(RoutedCommand.Local.Kind.VOLUME, kind("mute"))
        assertEquals("mute", local("mute")?.target)
        assertEquals(RoutedCommand.Local.Kind.VOLUME, kind("unmute"))
    }

    @Test
    fun wifiAndBluetoothOpenPanelsNotFakeToggles() {
        // Android forbids direct toggles; the router marks them "settings" honestly.
        assertEquals(RoutedCommand.Local.Kind.WIFI, kind("turn on wifi"))
        assertEquals("settings", local("turn on wifi")?.target)
        assertEquals("settings", local("turn off wifi")?.target)
        assertEquals(RoutedCommand.Local.Kind.WIFI, kind("wifi settings"))
        assertEquals(RoutedCommand.Local.Kind.BLUETOOTH, kind("turn on bluetooth"))
        assertEquals("settings", local("turn on bluetooth")?.target)
        assertEquals(RoutedCommand.Local.Kind.BLUETOOTH, kind("bluetooth settings"))
    }

    @Test
    fun shareAndScreenshot() {
        assertEquals(RoutedCommand.Local.Kind.SHARE, kind("share hello world"))
        assertEquals("hello world", local("share hello world")?.target)
        assertEquals(RoutedCommand.Local.Kind.SCREENSHOT, kind("screenshot"))
        assertEquals(RoutedCommand.Local.Kind.SCREENSHOT, kind("take a screenshot"))
        assertEquals(RoutedCommand.Local.Kind.SCREENSHOT, kind("screen shot"))
    }

    @Test
    fun goHomeIsRoutedToCode() {
        assertEquals(RoutedCommand.Local.Kind.HOME, kind("go home"))
        assertEquals(RoutedCommand.Local.Kind.HOME, kind("press home"))
    }

    @Test
    fun goBackIsRoutedToCode() {
        assertEquals(RoutedCommand.Local.Kind.BACK, kind("go back"))
        assertEquals(RoutedCommand.Local.Kind.BACK, kind("press back"))
    }

    @Test
    fun scrollDirectionsAreRoutedToCode() {
        assertEquals(RoutedCommand.Local.Kind.SCROLL, kind("scroll down"))
        assertEquals("down", local("scroll down")?.target)
        assertEquals(RoutedCommand.Local.Kind.SCROLL, kind("scroll up"))
        assertEquals("up", local("scroll up")?.target)
        assertEquals(RoutedCommand.Local.Kind.SCROLL, kind("scroll left"))
        assertEquals("left", local("scroll left")?.target)
        assertEquals(RoutedCommand.Local.Kind.SCROLL, kind("scroll right"))
        assertEquals("right", local("scroll right")?.target)
    }

    @Test
    fun scrollStepsAreParsed() {
        val r = local("scroll down x3")
        assertEquals(RoutedCommand.Local.Kind.SCROLL, r?.kind)
        assertEquals("down", r?.target)
        assertEquals("3", r?.body)
    }

    @Test
    fun deviceVerbPhrasingsDoNotShadowChat() {
        // Plain sentences that mention a device must still reach the model.
        assertTrue(CommandRouter.route("how do I mute my microphone") is RoutedCommand.Chat)
        assertTrue(CommandRouter.route("what time is it volume") is RoutedCommand.Chat)
        assertTrue(CommandRouter.route("tell me about wifi security") is RoutedCommand.Chat)
    }
}
