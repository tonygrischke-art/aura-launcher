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
        assertEquals(RoutedCommand.Local.Kind.OPEN_APP, kind("hey aura open camera"))
    }

    @Test
    fun emptyIsChat() {
        assertTrue(CommandRouter.route("") is RoutedCommand.Chat)
        assertTrue(CommandRouter.route("   ") is RoutedCommand.Chat)
    }
}
