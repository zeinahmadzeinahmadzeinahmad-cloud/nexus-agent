package com.nexusagent

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import kotlinx.coroutines.*
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.POST
import retrofit2.http.Body
import retrofit2.http.Header
import java.io.IOException

data class OpenRouterRequest(
    val model: String,
    val messages: List<Message>,
    val response_format: Map<String, String> = mapOf("type" to "json_object")
)

data class Message(val role: String, val content: String)
data class OpenRouterResponse(val choices: List<Choice>)
data class Choice(val message: Message)

interface OpenRouterApi {
    @POST("chat/completions")
    suspend fun chat(
        @Header("Authorization") auth: String,
        @Header("Content-Type") contentType: String,
        @Body body: OpenRouterRequest
    ): OpenRouterResponse
}

class MainActivity : ComponentActivity() {

    private val gson = Gson()
    private val job = Job()
    private val scope = CoroutineScope(Dispatchers.Main + job)
    
    private val retrofit = Retrofit.Builder()
        .baseUrl("https://openrouter.ai/api/v1/")
        .addConverterFactory(GsonConverterFactory.create())
        .build()
    private val api = retrofit.create(OpenRouterApi::class.java)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("nexus_prefs", Context.MODE_PRIVATE)
        setContent {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                MainScreen(prefs)
            }
        }
    }

    @Composable
    fun MainScreen(prefs: android.content.SharedPreferences) {
        val context = LocalContext.current
        var prompt by remember { mutableStateOf("") }
        var apiKey by remember { mutableStateOf(prefs.getString("openrouter_key", "") ?: "") }
        var isLoading by remember { mutableStateOf(false) }
        var resultText by remember { mutableStateOf("") }
        var actionJson by remember { mutableStateOf("") }
        var isAccessibilityEnabled by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            isAccessibilityEnabled = isAccessibilityServiceEnabled(context)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Nexus-Agent v2.0 (Standalone)",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(text = "OpenRouter API Key (BYOK)", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { 
                            apiKey = it
                            prefs.edit().putString("openrouter_key", it).apply()
                        },
                        label = { Text("sk-or-...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (isAccessibilityEnabled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer
                )
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isAccessibilityEnabled) "Accessibility Enabled" else "Accessibility Disabled",
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (!isAccessibilityEnabled) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text("Enable", fontSize = 12.sp)
                        }
                    }
                }
            }

            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                label = { Text("Enter Prompt (e.g., 'Open WhatsApp')") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 4
            )

            Button(
                onClick = {
                    if (prompt.isBlank() || apiKey.isBlank()) return@Button
                    isLoading = true
                    resultText = ""
                    actionJson = ""
                    
                    scope.launch {
                        try {
                            val payloadJson = callOpenRouter(prompt, apiKey)
                            val payload = gson.fromJson(payloadJson, ActionPayload::class.java)
                            actionJson = payloadJson
                            
                            val service = NexusAccessibilityService.instance
                            ActionExecutor.execute(context, payload, service)
                            
                            resultText = "Action Executed: ${payload.intent}\nConfidence: ${payload.confidence}"
                        } catch (e: Exception) {
                            resultText = "Error: ${e.message}"
                        } finally {
                            isLoading = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !isLoading
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text("Orchestrate & Execute")
            }

            if (resultText.isNotEmpty()) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(text = "Result", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(text = resultText)
                    }
                }
            }
        }
    }

    private suspend fun callOpenRouter(prompt: String, apiKey: String): String = withContext(Dispatchers.IO) {
        val systemPrompt = "You are an intent router for an Android AI agent. Respond ONLY with valid JSON: {\"intent\": \"open_app|web_search|text_answer\", \"confidence\": 0.9, \"actions\": [{\"type\": \"open_app\", \"parameters\": {\"app_name\": \"WhatsApp\"}}], \"metadata\": {\"requires_confirmation\": false, \"notes\": \"\"}}"
        val request = OpenRouterRequest(
            model = "google/gemini-2.0-flash-001",
            messages = listOf(Message("system", systemPrompt), Message("user", prompt))
        )
        val response = api.chat(auth = "Bearer $apiKey", contentType = "application/json", body = request)
        val content = response.choices.firstOrNull()?.message?.content ?: throw IOException("Empty response")
        return@withContext content.replace("```json", "").replace("```", "").trim()
    }

    private fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val enabledServices = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return enabledServices.contains("com.nexusagent/.NexusAccessibilityService")
    }

    override fun onDestroy() {
        super.onDestroy()
        job.cancel()
    }
}
