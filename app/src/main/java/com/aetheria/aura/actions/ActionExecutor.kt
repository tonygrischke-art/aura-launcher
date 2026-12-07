package com.aetheria.aura.actions

import com.aetheria.aura.actions.AuraAction

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.core.content.ContextCompat

/** Result of executing an [AuraAction]. */
sealed class ActionResult {
    data class Success(val message: String? = null) : ActionResult()
    data class Error(val reason: String) : ActionResult()
}

object ActionExecutor {

    fun execute(ctx: Context, action: AuraAction, pm: PackageManager? = null): ActionResult {
        val pkgMgr = pm ?: ctx.packageManager
        return try {
            when (action) {
                is AuraAction.OpenApp -> openApp(ctx, pkgMgr, action.target)
                is AuraAction.OpenUrl -> openUrl(ctx, pkgMgr, action.url)
                is AuraAction.Call -> call(ctx, action.phoneNumber)
                is AuraAction.SendSms -> sms(ctx, action.phoneNumber, action.message)
                is AuraAction.Say -> say(ctx, action.text)
                AuraAction.Unknown ->
                    ActionResult.Error("No on-device model is running yet, so I can't interpret that command")
            }
        } catch (e: Exception) {
            ActionResult.Error("Action failed: ${e.message}")
        }
    }

    private fun openApp(ctx: Context, pm: PackageManager, rawTarget: String): ActionResult {
        val target = rawTarget.trim().lowercase()
        if (target.isEmpty()) return ActionResult.Error("Empty app name")
        val direct = pm.getLaunchIntentForPackage(target)
        if (direct != null) {
            direct.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(direct)
            return ActionResult.Success("Launched app: $target")
        }
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val match = pm.queryIntentActivities(main, 0)
            .firstOrNull { it.loadLabel(pm).toString().lowercase().contains(target) }
            ?: return ActionResult.Error("No matching app found for: $target")
        val launch = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            ?: return ActionResult.Error("App cannot be launched: $target")
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(launch)
        return ActionResult.Success("Launched app: ${match.loadLabel(pm)}")
    }

    private fun openUrl(ctx: Context, pm: PackageManager, url: String): ActionResult {
        val u = url.trim()
        if (u.isEmpty()) return ActionResult.Error("Empty URL")
        val full = if (u.startsWith("http://") || u.startsWith("https://")) u else "https://$u"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(full)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.resolveActivity(pm) == null) return ActionResult.Error("No browser found for: $full")
        ctx.startActivity(intent)
        return ActionResult.Success("Opened URL: $full")
    }

    private fun call(ctx: Context, raw: String): ActionResult {
        val num = raw.replace(Regex("[^0-9+]"), "")
        if (num.isEmpty()) return ActionResult.Error("Empty phone number")
        val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED
        val intent = Intent(if (granted) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.parse("tel:$num"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
        return ActionResult.Success(if (granted) "Calling: $num" else "Opened dialer for: $num")
    }

    private fun sms(ctx: Context, raw: String, message: String?): ActionResult {
        val num = raw.replace(Regex("[^0-9+]"), "")
        if (num.isEmpty()) return ActionResult.Error("Empty phone number")
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$num"))
            .putExtra("sms_body", message ?: "")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
        return ActionResult.Success("Opened SMS composer for: $num")
    }

    private fun say(ctx: Context, text: String): ActionResult {
        if (text.isBlank()) return ActionResult.Error("Empty text to speak")
        Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()
        return ActionResult.Success("Said: ${text.take(50)}")
    }
}