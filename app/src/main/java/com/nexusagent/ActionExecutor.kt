package com.nexusagent

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo

object ActionExecutor {
    private const val TAG = "NexusActionExecutor"

    suspend fun execute(context: Context, payload: ActionPayload, service: NexusAccessibilityService?) {
        Log.d(TAG, "Executing payload: ${payload.intent}")
        
        for (action in payload.actions) {
            try {
                when (action.type) {
                    "open_app" -> openApp(context, action.parameters["app_name"] as? String ?: "unknown")
                    "web_search" -> webSearch(context, action.parameters["query"] as? String ?: "search")
                    "set_timer" -> setTimer(context, action.parameters["duration_seconds"] as? Int ?: 60)
                    "navigate" -> navigate(context, action.parameters["destination"] as? String ?: "home")
                    "click_element" -> clickElement(service, action.parameters)
                    else -> Log.w(TAG, "Unknown action type: ${action.type}")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error executing action ${action.type}", e)
            }
        }
    }

    private fun openApp(context: Context, appName: String) {
        Log.d(TAG, "Opening app: $appName")
        
        if (appName.contains(".") && !appName.contains(" ")) {
            val intent = context.packageManager.getLaunchIntentForPackage(appName)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return
            }
        }

        val resolvedPackage = resolvePackageName(context, appName)
        
        if (resolvedPackage != null) {
            val intent = context.packageManager.getLaunchIntentForPackage(resolvedPackage)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                Log.d(TAG, "Successfully opened: $resolvedPackage")
                return
            }
        }
        
        Log.w(TAG, "Could not resolve app: $appName. Opening Play Store.")
        val playStoreIntent = Intent(Intent.ACTION_VIEW).apply {
            data = Uri.parse("market://search?q=cn=$appName")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(playStoreIntent)
    }

    private fun resolvePackageName(context: Context, appName: String): String? {
        val pm = context.packageManager
        val installedApps = pm.getInstalledApplications(0)
        val targetName = appName.lowercase().trim()

        for (app in installedApps) {
            val label = pm.getApplicationLabel(app).toString().lowercase()
            if (label == targetName) return app.packageName
        }

        for (app in installedApps) {
            val label = pm.getApplicationLabel(app).toString().lowercase()
            if (label.contains(targetName)) return app.packageName
        }

        for (app in installedApps) {
            val pkg = app.packageName.lowercase()
            if (pkg.endsWith(targetName) || pkg.contains(".${targetName}")) return app.packageName
        }

        return null
    }

    private fun webSearch(context: Context, query: String) {
        val intent = Intent(Intent.ACTION_WEB_SEARCH).apply {
            putExtra(Intent.EXTRA_QUERY, query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun setTimer(context: Context, seconds: Int) {
        val intent = Intent("com.android.deskclock.SET_ALARM").apply {
            putExtra("com.android.deskclock.EXTRA_TIMER", seconds)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun navigate(context: Context, destination: String) {
        val uri = Uri.parse("geo:0,0?q=$destination")
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun clickElement(service: NexusAccessibilityService?, params: Map<String, Any>) {
        if (service == null) return
        val textToFind = params["text"] as? String ?: return
        
        service.runOnUiThread {
            val rootNode = service.rootInActiveWindow ?: return@runOnUiThread
            val nodes = rootNode.findAccessibilityNodeInfosByText(textToFind)
            if (nodes.isNotEmpty()) {
                nodes.first().performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
        }
    }
}

data class ActionPayload(
    val intent: String,
    val confidence: Float,
    val actions: List<Action>,
    val metadata: Map<String, Any>
)

data class Action(
    val type: String,
    val parameters: Map<String, Any>
)
