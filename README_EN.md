```markdown
# ⚡ Valorant Match Analyzer & Tactical AI

> A full-stack web application built for match performance analysis, combining player statistics retrieval, multimodal screenshot processing, and tactical AI coaching powered by Google Gemini.

---

## 🚀 About the Project
**Valorant Match Analyzer** is a portfolio-ready enterprise-grade backend application designed to provide tactical insights for Valorant players. Whether through player tag lookup or visual analysis of match scoreboards (via screenshot upload or clipboard paste `Ctrl+V`), the system processes player metrics and delivers professional-grade strategic coaching tips.

Engineered with a strong emphasis on **resilience, fault tolerance, and clean architecture**, the application features automated fallbacks, dynamic mock generation, and a transparent contingency mode to ensure zero downtime even under external API rate limits or network throttling.

---

## 🛠️ Tech Stack & Architecture

### **Backend**
* **Java 17** (Modern JVM features)
* **Spring Boot 3.5.6** (REST Controllers, Dependency Injection, Exception Handling)
* **Spring Data JPA / Hibernate** (Object-Relational Mapping & Data Auditing)
* **PostgreSQL 18** (Relational Database for persistent analysis history)
* **RestTemplate & Jackson** (HTTP Client communication and JSON parsing)

### **Artificial Intelligence & External Integrations**
* **Google Gemini API (`gemini-3.5-flash`)**: Utilized for both text-based tactical generation and multimodal vision processing (OCR and scoreboard data extraction).
* **Multi-Model Resilient Fallback Strategy**: Automatic runtime fallback sequence (`gemini-3.5-flash` $\rightarrow$ `gemini-3.8-flash` $\rightarrow$ `gemini-flash-latest`) with built-in handling for server overloads (`503 Service Unavailable`).
* **Dynamic Riot/Match Fallback Engine**: Generates realistic randomized player telemetry (agents, K/D ratios, and headshot percentages) when external match APIs are unconfigured or rate-limited.

### **Frontend**
* **HTML5, CSS3, JavaScript (ES6+)**
* **Modern UI & UX**: Integrated drag-and-drop zone and native clipboard listener (`paste` / `Ctrl+V`) for instant screenshot analysis.

---

## 🏗️ System Architecture & Workflow

```text
[ Client (Browser) ] 
       │
       ├──► POST /api/analysis/player (Nickname Search)
       │         └──► RiotApiClient / Dynamic Fallback Generator
       │
       └──► POST /api/analysis/screenshot (Multimodal Image)
                 └──► GeminiApiClient (Vision OCR & Parsing)
                           │
                           ▼
             [ Gemini AI Model with Fallback ]
                           │
        (If online)        │        (If overloaded / HTTP 503)
      Custom AI Tips       │       Graceful Contingency Mode
                           ▼
             [ MatchAnalysisService ] ──► [ PostgreSQL DB ]
                           │
                           ▼
                 [ JSON REST Response ]
✨ Key Features
Dual Analysis Modes:

By Nickname: Searches player stats and queries the AI coach.

Multimodal Vision: Upload or paste (Ctrl+V) a post-game scoreboard or Tracker.gg screenshot for instant AI extraction.

Graceful Contingency & Fault Tolerance:

Protects users against HTTP 502/503 errors. If Google's servers experience high demand, the system gracefully activates a contingency mode, saving the match record to the database while providing essential, structured baseline tips with a transparent notification badge.

Persistent History: Every generated analysis is permanently stored in a PostgreSQL database via Spring Data JPA.

⚙️ Getting Started Locally
Prerequisites
Java 17 Development Kit (JDK)

PostgreSQL Database instance

Maven

Environment Setup
Clone the repository and configure your environment variables in application.properties:

Properties
spring.datasource.url=jdbc:postgresql://localhost:5432/match_analyzer
spring.datasource.username=your_db_user
spring.datasource.password=your_db_password

# Gemini API Configuration
gemini.api.base-url=[https://generativelanguage.googleapis.com/v1beta](https://generativelanguage.googleapis.com/v1beta)
gemini.api.key=\${GEMINI_API_KEY:mock_key}
gemini.api.model=gemini-3.5-flash
gemini.api.fallback-models=gemini-3.8-flash,gemini-flash-latest
Running the Application
Bash
mvn spring-boot:run
Access the application in your browser at: http://localhost:8080

Developed with a focus on enterprise backend patterns and resilient AI integration.
