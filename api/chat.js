
export default async function handler(req, res) {

  // Allow the GitHub Pages website
  res.setHeader(
    "Access-Control-Allow-Origin",
    "https://kallepallisradevi-cmyk.github.io"
  );

  res.setHeader(
    "Access-Control-Allow-Methods",
    "POST, OPTIONS"
  );

  res.setHeader(
    "Access-Control-Allow-Headers",
    "Content-Type"
  );

  // Handle browser preflight requests
  if (req.method === "OPTIONS") {
    return res.status(200).end();
  }

  if (req.method !== "POST") {
    return res.status(405).json({
      error: "Method not allowed"
    });
  }

  try {

    // Read secret API key from Vercel
    const apiKey = process.env.GEMINI_API_KEY;

    if (!apiKey) {
      return res.status(500).json({
        error: "GEMINI_API_KEY is missing in Vercel"
      });
    }

    // Read user message
    const message = req.body?.message;

    if (
      typeof message !== "string" ||
      !message.trim()
    ) {
      return res.status(400).json({
        error: "Please provide a message"
      });
    }

    // Connect to Gemini AI
    const response = await fetch(
      "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent",
      {
        method: "POST",

        headers: {
          "Content-Type": "application/json",
          "x-goog-api-key": apiKey
        },

        body: JSON.stringify({

          systemInstruction: {
            parts: [{
              text: "You are JARVIS, a helpful personal AI assistant. Answer clearly and politely. Understand Telugu and English. Reply in the language the user uses."
            }]
          },

          contents: [{
            role: "user",
            parts: [{
              text: message.trim()
            }]
          }],

          generationConfig: {
            maxOutputTokens: 2048
          }

        })
      }
    );

    const data = await response.json();

    // Handle Gemini errors
    if (!response.ok) {

      console.error(
        "Gemini API error:",
        data
      );

      return res.status(response.status).json({
        error:
          data.error?.message ||
          "Gemini AI request failed"
      });
    }

    // Extract AI answer
    const answer =
      data.candidates?.[0]?.content?.parts
        ?.map(part => part.text || "")
        .join("")
        .trim();

    if (!answer) {
      return res.status(502).json({
        error: "Gemini returned an empty answer"
      });
    }

    // Send answer to JARVIS website
    return res.status(200).json({
      answer: answer
    });

  } catch (error) {

    console.error("JARVIS server error:", error);

    return res.status(500).json({
      error: "Server error. Please try again."
    });

  }

}
