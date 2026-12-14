# ⚡ Valorant Match Analyzer & Tactical AI

<p>
  <a href="./README.md">🇧🇷 Português</a> · <strong>🇺🇸 English</strong>
</p>

> A full-stack web application built for Valorant match performance analysis, combining player statistics retrieval, multimodal screenshot processing, and tactical AI coaching powered by Google Gemini.

### 🌐 Live Demo (Production)
* **Application:** https://match-analyzer-wthc.onrender.com/
* **Health Check:** https://match-analyzer-wthc.onrender.com/actuator/health
* **Infrastructure:** Dockerized Spring Boot app hosted on **Render** + serverless PostgreSQL database on **Neon**.

> *Note: Because the app runs on Render's free tier, the first request after an idle period may take a few seconds while the container wakes up (cold start).*

---

## 🚀 About the Project
**Valorant Match Analyzer** is a portfolio- and production-ready full-stack application designed to provide tactical insights for Valorant players. Whether through Riot ID lookup (`nick#tag`) or visual analysis of match scoreboards (via file upload, drag-and-drop, or direct clipboard paste with `Ctrl+V`), the system processes player metrics and delivers Radiant-level strategic coaching tips.

Engineered with a strong emphasis on **resilience, fault tolerance, and clean architecture**, the application features automated model fallbacks, dynamic match data generation, per-IP rate limiting, and a transparent contingency mode to ensure zero downtime even under external API rate limits or network instability.

---

## 🛠️ Tech Stack & Architecture

### **Backend**
* **Java 17** (Records, Text Blocks, Streams)
* **Spring Boot 3.5.6** (REST Controllers, Spring Boot Actuator, Global Exception Handling with `ProblemDetail`)
* **Spring Data JPA / Hibernate** (Object-Relational Mapping & Persistence)
* **PostgreSQL / Neon** (Relational database for persistent analysis history)
* **RestTemplate & Jackson** (HTTP communication, Structured Outputs, and JSON parsing)
* **Lombok** (Builder pattern & boilerplate reduction)

### **Artificial Intelligence & External Integrations**
* **Google Gemini API (`gemini-3.5-flash`)**: Used for both text-based tactical generation and multimodal vision processing (OCR and structured scoreboard extraction).
* **Multi-Model Resilient Fallback Strategy**: Automatic runtime fallback chain (`gemini-3.5-flash` → `gemini-3.8-flash` → `gemini-flash-latest`) with built-in handling for server overloads (`502/503/504`) and timeouts.
* **HenrikDev Valorant API v3 + Dynamic Fallback Engine**: Fetches real match data from `/valorant/v3/matches/{region}/{name}/{tag}` and generates realistic randomized player telemetry (agents, K/D, and headshot percentage) whenever external APIs are unconfigured or rate-limited (`401/404/429`).

### **Frontend**
* **HTML5, CSS3, JavaScript (ES6+)**
* **Tactical Dark Mode UI & UX**: Integrated drag-and-drop zone, native clipboard listener (`paste` / `Ctrl+V`) with instant screenshot preview, and a clickable recent analyses list.

### **Infrastructure & Deployment**
* **Docker** (multi-stage build with Maven 3.9 and Eclipse Temurin 17 JRE)
* **Render** (containerized web hosting with `/actuator/health` monitoring)
* **Neon** (serverless cloud PostgreSQL)

---

## 🏗️ System Architecture & Workflow

```text
[ Client (Browser) ]
       │
       ├──► GET  /api/analysis                  (Latest 10 saved analyses)
       │
       ├──► POST /api/analysis/{playerNick}     (Riot ID lookup: nick#tag)
       │         └──► RateLimitFilter ──► RiotApiClient (HenrikDev v3) / Dynamic Fallback
       │
       └──► POST /api/analysis/screenshot       (Multimodal Image via FormData)
                 └──► RateLimitFilter ──► GeminiApiClient (Vision OCR & Structured JSON)
                           │
                           ▼
             [ Gemini AI Model with Fallback ]
                           │
        (If online)        │        (If overloaded / HTTP 502/503)
      Custom AI Tips       │       Transparent Contingency Mode
                           ▼
             [ MatchAnalysisService ] ──► [ PostgreSQL (Neon) ]
                           │
                           ▼
                 [ JSON REST Response ]
```

---

## ✨ Key Features

* **Dual Analysis Modes**:
  * **By Riot ID (`nick#tag`)**: Fetches stats from the player's latest match (calculating real Headshot %) and queries the AI coach.
  * **Multimodal Vision**: Upload, drag-and-drop, or paste (`Ctrl+V`) a post-game scoreboard or Tracker.gg screenshot for instant stat extraction and coaching via Gemini Vision.
* **Graceful Contingency & Fault Tolerance**:
  * Shields users from HTTP `502/503` errors. If AI servers experience high demand, the system seamlessly activates a **Contingency Mode**, persists the match analysis to PostgreSQL, and delivers structured baseline tactical guidelines with a transparent UI notice.
* **Rate Limiting & Health Check**:
  * Per-IP protection on `POST /api/analysis/**` endpoints (HTTP `429 Too Many Requests` with `Retry-After` header) and `/actuator/health` for cloud readiness monitoring.
* **Persistent History**:
  * Every generated analysis is stored in PostgreSQL via Spring Data JPA and displayed in the **Recent Analyses** section.

---

## ⚙️ Getting Started Locally

### **Prerequisites**
* Java 17 Development Kit (JDK)
* Local PostgreSQL instance (`match_analyzer` database) or a **Neon** database
* Maven 3.9+

### **Environment Configuration**
All sensitive settings use environment variables with safe defaults for local development (see `.env.example`):

```properties
DB_URL=jdbc:postgresql://localhost:5432/match_analyzer
DB_USERNAME=postgres
DB_PASSWORD=your_db_password
PORT=8080
RATE_LIMIT_PER_MINUTE=10

# Optional API keys (leave mock_key to run in demo/contingency mode)
RIOT_API_KEY=mock_key
GEMINI_API_KEY=mock_key
```

### **Running & Testing**
```bash
# Run automated tests (offline — no database or API keys required)
mvn test

# Start the application locally
mvn spring-boot:run
```
Open the application at: `http://localhost:8080`
Health check endpoint: `http://localhost:8080/actuator/health`

---

## 🐳 Docker Deployment (Render + Neon)

The project includes a production-ready multi-stage `Dockerfile` (currently deployed on **Render** backed by **Neon**):

```bash
docker build -t match-analyzer .
docker run -p 8080:8080 \
  -e DB_URL="jdbc:postgresql://<neon-host>/neondb?sslmode=require" \
  -e DB_USERNAME=user \
  -e DB_PASSWORD=password \
  -e GEMINI_API_KEY=your_gemini_key \
  -e RIOT_API_KEY=your_henrikdev_key \
  match-analyzer
```

---
*Developed with a focus on enterprise backend patterns and resilient AI integration.*
