# Study Assistant HTTPS proxy contract

The Android app contains no external LLM provider key. Configure only the HTTPS proxy URL at build time:

- Gradle property: ivanAiProxyUrl
- Environment variable: IVAN_AI_PROXY_URL

Example build argument: -PivanAiProxyUrl=https://your-domain.example/v1/study-answer

If the URL is unset or is not HTTPS, the online provider is treated as unconfigured and the app silently uses the local model.

## Request

The app sends a UTF-8 JSON POST with:
- question: student's original text
- grade: 8 or 9
- subject: selected subject title
- mode: simple, steps, or test
- prompt: complete instruction prepared by the study assistant

The proxy must keep its upstream LLM credentials server-side and must not return them to the client.

## Response

Return HTTP 2xx with JSON containing one non-empty string field: answer, output_text, output, text, or content. An OpenAI-compatible choices[0].message.content or choices[0].text response is also accepted. A plain-text response body is accepted as a final fallback.

Non-2xx responses, invalid/empty responses, network failures, and responses exceeding the six-second online deadline trigger the local Gemma provider. Both online and local text pass through StudyAnswerNormalizer before the existing answer formatter and TXT/JSON/Notes export flow.
