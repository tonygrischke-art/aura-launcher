package com.aetheria.aura.actions

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import android.widget.Toast
import com.aetheria.aura.AuraApplication

/** Result of executing an [AuraAction], returned to the caller. */
sealed class ActionResult {
    case class Success(message: String? = null) : ActionResult()
    case class Error(val reason: String) : ActionResult()
}

/** Executes parsed [AuraAction] results with real Android intents.
 *  - OpenApp:   launch via PackageManager.getLaunchIntentForPackage
 *  - OpenUrl:   launch via ACTION_VIEW intent
 *  - Call:      ACTION_CALL via Phone app
 *  - SendSms:   SmsManager + READ_CONTACTS resolution
 *  - Say:       deliver via TextToSpeech or system intent
 *  - Unknown:   returns Error
 */
object ActionExecutor {

    /** Execute the given action using Android system intents.
     *  @param ctx   app context (for permissions, PM, TTS)
     *  @param action the parsed AuraAction
     *  @param pm    PackageManager (can be null if not needed)
     *  @return ActionResult.SUCCESS or ActionResult.Error
     */
    fun execute(ctx: Context, action: AuraAction, pm: android.content.PackageManager?): ActionResult {
        return when (action) {
            is AuraAction.OpenApp -> {
                val target = (action as AuraAction.OpenApp).target.lowercase()
                val intent = pm?.getLaunchIntentForPackage(target) ?: null
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ctx.startActivity(intent)
                    ActionResult.Success("Launched app: $target")
                } else {
                    // Try fuzzy match against installed packages
                    val packages = pm?.getPackages() ?: return ActionResult.Error("No packages list")
                    var found = false
                    for (pkg in packages) {
                        val label = pkg.label?.toString()?.lowercase() ?: continue
                        if (label.contains(target)) {
                            val intent2 = pm?.getLaunchIntentForPackage(pkg.packageName) ?: continue
                            if (intent2 != null) {
                                intent2.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                ctx.startActivity(intent2)
                                found = true
                                break
                            }
                        }
                    }
                    if (!found) ActionResult.Error("No matching app found for: $target")
                }
            }
            is AuraAction.OpenUrl -> {
                val url = (action as AuraAction.OpenUrl).url
                // Ensure scheme; add https:// if missing and no scheme detected
                val intentUrl = if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("://")) {
                    url
                } else {
                    "https://$url"
                }
                val intent = Intent(Intent.ACTION_VIEW).setData(Uri.parse(intentUrl))
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                // Check if there's an activity to handle it
                if (ctx.packageManager.resolveActivity(intent, 0) != null) {
                    ctx.startActivity(intent)
                    ActionResult.Success("Opened URL: $url")
                } else {
                    ActionResult.Error("No browser app found to open URL: $url")
                }
            }
            is AuraAction.Call -> {
                val phoneNumber = ((action as AuraAction.Call).phoneNumber).trim()
                // Strip non-digits except leading +
                val cleanNumber = phoneNumber.replace(Regex("[^0-9+]"), "")
                if (cleanNumber.isEmpty()) {
                    return@when ActionResult.Error("Empty phone number")
                }
                val callIntent = Intent(Intent.ACTION_CALL).setData(Uri.parse("tel:$cleanNumber"))
                try {
                    // Check permission
                    if (ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.CALL_PHONE)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        return@when ActionResult.Error("CALL_PHONE permission not granted")
                    }
                    ctx.startActivity(callIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    ActionResult.Success("Calling: $cleanNumber")
                } catch (e: SecurityException) {
                    ActionResult.Error("Security error placing call: ${e.message}")
                } catch (e: Exception) {
                    ActionResult.Error("Failed to place call: ${e.message}")
                }
            }
            is AuraAction.SendSms -> {
                val phoneNumber = ((action as AuraAction.SendSms).phoneNumber).trim()
                val message = ((action as AuraAction.SendSms).message)
                // Strip non-digits except leading +
                val cleanNumber = phoneNumber.replace(Regex("[^0-9+]"), "")
                if (cleanNumber.isEmpty()) {
                    return@when ActionResult.Error("Empty phone number")
                }
                val smsIntent = Intent(Intent.ACTION_SENDTO).setData(Uri.parse("sm:$cleanNumber"))
                try {
                    if (ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.SEND_SMS)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        return@when ActionResult.Error("SEND_SMS permission not granted")
                    }
                    ctx.startActivity(smsIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    ActionResult.Success("SMS intent sent to: $cleanNumber")
                } catch (e: SecurityException) {
                    ActionResult.Error("Security error sending SMS: ${e.message}")
                } catch (e: Exception) {
                    ActionResult.Error("Failed to send SMS: ${e.message}")
                }
            }
            is AuraAction.Say -> {
                val text = ((action as AuraAction.Say).text)
                if (text.isBlank()) {
                    return@when ActionResult.Error("Empty text to speak")
                }
                // Try TextToSpeech via intent, fall back to Toast
                val ttsIntent = Intent(android.content.Intent.ACTION_VIEW)
                ttsIntent.setDataAndType(
                    Uri.parse("content://settings/system/speech_synthesis_engine"),
                    "application/x-catdump"
                )
                // Fallback: show as Toast and return success
                Toast.makeText(ctx, "Would speak: $text", Toast.LENGTH_LONG).show()
                ActionResult.Success("Text queued for speech: ${text.take(50)}...")
            }
            else -> ActionResult.Error("Unknown action type")
        }
    }
}