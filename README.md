# ⚡ Valorant Match Analyzer & Tactical AI

<p>
  <strong>🇧🇷 Português</strong> · <a href="./README_EN.md">🇺🇸 English</a>
</p>

> Uma aplicação full-stack construída para análise de desempenho de partidas de Valorant, combinando recuperação de estatísticas de jogadores, processamento multimodal de prints e coaching tático por inteligência artificial com o Google Gemini.

### 🌐 Demo ao Vivo (Produção)
* **Aplicação:** https://match-analyzer-wthc.onrender.com/
* **Health Check:** https://match-analyzer-wthc.onrender.com/actuator/health
* **Infraestrutura:** Backend & Front-end hospedados em container Docker no **Render** + banco de dados PostgreSQL serverless no **Neon**.

> *Nota: Por utilizar o plano gratuito do Render, a primeira requisição após um período de inatividade pode levar alguns segundos até a instância acordar (cold start).*

---

## 🚀 Sobre o Projeto
O **Valorant Match Analyzer** é uma aplicação full-stack pronta para portfólio e produção, projetada para fornecer insights táticos para jogadores de Valorant. Seja através da busca por Riot ID (`nick#tag`) ou da análise visual de placares de partidas (via upload de print, *Drag-and-Drop* ou colagem direta com `Ctrl+V`), o sistema processa métricas e entrega dicas de coaching estratégico de nível Radiante.

Desenvolvido com forte ênfase em **resiliência, tolerância a falhas e arquitetura limpa**, o projeto conta com fallbacks automatizados, geração de dados dinâmicos simulados, rate limiting por IP e um modo de contingência transparente para garantir zero indisponibilidade mesmo sob limites de taxa de APIs externas ou instabilidade de rede.

---

## 🛠️ Tecnologias e Arquitetura

### **Backend**
* **Java 17** (Records, Text Blocks, Streams)
* **Spring Boot 3.5.6** (REST Controllers, Spring Boot Actuator, Tratamento Global de Exceções com `ProblemDetail`)
* **Spring Data JPA / Hibernate** (Mapeamento Objeto-Relacional e Persistência)
* **PostgreSQL / Neon** (Banco de dados relacional para histórico persistente de análises)
* **RestTemplate & Jackson** (Comunicação HTTP, Structured Outputs e parsing de JSON)
* **Lombok** (Padrão Builder e redução de boilerplate)

### **Inteligência Artificial e Integrações Externas**
* **Google Gemini API (`gemini-3.5-flash`)**: Utilizado tanto para geração de texto tático quanto para processamento de visão multimodal (OCR e extração estruturada de dados de placar).
* **Estratégia de Fallback Resiliente de Modelos**: Sequência automática em tempo de execução (`gemini-3.5-flash` → `gemini-3.8-flash` → `gemini-flash-latest`) com tratamento embutido para sobrecarga (`502/503/504`) e timeouts.
* **Integração HenrikDev Valorant API v3 + Fallback Dinâmico**: Consulta partidas reais em `/valorant/v3/matches/{region}/{name}/{tag}` e gera telemetria realista e variada de jogadores (agentes, K/D e taxas de headshot) quando a API externa não está configurada ou atinge limites de taxa (`401/404/429`).

### **Frontend**
* **HTML5, CSS3, JavaScript (ES6+)**
* **UI & UX Dark Mode Tático**: Zona de *Drag-and-Drop* integrada, listener nativo de área de transferência (`paste` / `Ctrl+V`) com preview instantâneo de prints e lista clicável de análises recentes.

### **Infraestrutura & Deploy**
* **Docker** (build multi-stage com Maven 3.9 e Eclipse Temurin 17 JRE)
* **Render** (hospedagem da aplicação com monitoramento via `/actuator/health`)
* **Neon** (PostgreSQL serverless em nuvem)

---

## 🏗️ Arquitetura e Fluxo do Sistema

```text
[ Cliente (Navegador) ]
       │
       ├──► GET  /api/analysis                  (Histórico das últimas 10 análises)
       │
       ├──► POST /api/analysis/{playerNick}     (Busca por Riot ID: nick#tag)
       │         └──► RateLimitFilter ──► RiotApiClient (HenrikDev v3) / Fallback Dinâmico
       │
       └──► POST /api/analysis/screenshot       (Imagem Multimodal via FormData)
                 └──► RateLimitFilter ──► GeminiApiClient (Visão OCR & Structured JSON)
                           │
                           ▼
             [ Modelo de IA Gemini com Fallback ]
                           │
        (Se online)        │        (Se sobrecarregado / HTTP 502/503)
      Dicas Personalizadas │       Modo de Contingência Transparente
                           ▼
             [ MatchAnalysisService ] ──► [ PostgreSQL (Neon) ]
                           │
                           ▼
                 [ Resposta JSON REST ]
```

---

## ✨ Principais Funcionalidades

* **Modos de Análise Duplos**:
  * **Por Riot ID (`nick#tag`)**: Busca estatísticas da última partida do jogador (com cálculo real de Headshot %) e consulta o coach de IA.
  * **Visão Multimodal**: Envie, arraste ou cole (`Ctrl+V`) um print de fim de partida ou do Tracker.gg para extração instantânea de estatísticas e dicas via Gemini Vision.
* **Contingência Graciosa e Tolerância a Falhas**:
  * Protege os usuários contra erros HTTP `502/503`. Se os servidores de IA sofrerem alta demanda, o sistema ativa um **Modo de Contingência** elegante, salvando o registro da partida no PostgreSQL e exibindo diretrizes táticas essenciais com um banner de aviso transparente na interface.
* **Rate Limiting & Health Check**:
  * Proteção por IP nos endpoints `POST /api/analysis/**` (HTTP `429 Too Many Requests` com header `Retry-After`) e endpoint `/actuator/health` para monitoramento em nuvem.
* **Histórico Persistente**:
  * Cada análise é salva permanentemente no PostgreSQL via Spring Data JPA e exibida na seção **Análises Recentes** da interface.

---

## ⚙️ Como Executar Localmente

### **Pré-requisitos**
* Java 17 Development Kit (JDK)
* PostgreSQL rodando localmente (banco `match_analyzer`) ou uma instância no **Neon**
* Maven 3.9+

### **Configuração do Ambiente**
Todas as configurações sensíveis usam variáveis de ambiente com valores padrão seguros para desenvolvimento local (consulte `.env.example`):

```properties
DB_URL=jdbc:postgresql://localhost:5432/match_analyzer
DB_USERNAME=postgres
DB_PASSWORD=sua_senha_db
PORT=8080
RATE_LIMIT_PER_MINUTE=10

# Chaves opcionais (deixe mock_key para testar em modo demonstração/contingência)
RIOT_API_KEY=mock_key
GEMINI_API_KEY=mock_key
```

### **Executando e Testando**
```bash
# Rodar os testes automatizados (não requer banco nem internet)
mvn test

# Subir a aplicação localmente
mvn spring-boot:run
```
Acesse a aplicação no navegador em: `http://localhost:8080`
Health check disponível em: `http://localhost:8080/actuator/health`

---

## 🐳 Deploy com Docker (Render + Neon)

O projeto inclui um `Dockerfile` multi-stage pronto para produção (atualmente publicado no **Render** conectado ao **Neon**):

```bash
docker build -t match-analyzer .
docker run -p 8080:8080 \
  -e DB_URL="jdbc:postgresql://<host-neon>/neondb?sslmode=require" \
  -e DB_USERNAME=usuario \
  -e DB_PASSWORD=senha \
  -e GEMINI_API_KEY=sua_chave_gemini \
  -e RIOT_API_KEY=sua_chave_henrikdev \
  match-analyzer
```

---
*Desenvolvido com foco em padrões de backend corporativo e integração resiliente com IA.*
