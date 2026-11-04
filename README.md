# ⚡ Valorant Match Analyzer & Tactical AI

> Uma aplicação full-stack construída para análise de desempenho de partidas, combinando recuperação de estatísticas de jogadores, processamento multimodal de prints e coaching tático por inteligência artificial com o Google Gemini.

---

## 🚀 Sobre o Projeto
O **Valorant Match Analyzer** é uma aplicação backend de nível corporativo pronta para portfólio, projetada para fornecer insights táticos para jogadores de Valorant. Seja através de busca por tag de jogador ou análise visual de placares de partidas (via upload de print ou colagem com `Ctrl+V`), o sistema processa métricas e entrega dicas de coaching estratégico de alto nível.

Desenvolvido com forte ênfase em **resiliência, tolerância a falhas e arquitetura limpa**, o projeto conta com fallbacks automatizados, geração de dados dinâmicos simulados e um modo de contingência transparente para garantir zero indisponibilidade mesmo sob limites de taxa de APIs externas ou instabilidade de rede.

---

## 🛠️ Tecnologias e Arquitetura

### **Backend**
* **Java 17** (Recursos modernos da JVM)
* **Spring Boot 3.5.6** (REST Controllers, Injeção de Dependências, Tratamento de Exceções)
* **Spring Data JPA / Hibernate** (Mapeamento Objeto-Relacional e Auditoria de Dados)
* **PostgreSQL 18** (Banco de dados relacional para histórico persistente de análises)
* **RestTemplate & Jackson** (Comunicação via Cliente HTTP e parsing de JSON)

### **Inteligência Artificial e Integrações Externas**
* **Google Gemini API (`gemini-3.5-flash`)**: Utilizado tanto para geração de texto tático quanto para processamento de visão multimodal (OCR e extração de dados de placar).
* **Estratégia de Fallback Resiliente de Modelos**: Sequência automática de fallback em tempo de execução (`gemini-3.5-flash` $\rightarrow$ `gemini-3.8-flash` $\rightarrow$ `gemini-flash-latest`) com tratamento embutido para sobrecarga de servidores (`503 Service Unavailable`).
* **Mecanismo Dinâmico de Fallback para Partidas**: Gera telemetria realista e variada de jogadores (agentes, K/D e taxas de headshot) quando as APIs externas não estão configuradas ou atingem limites de taxa.

### **Frontend**
* **HTML5, CSS3, JavaScript (ES6+)**
* **UI & UX Moderna**: Zona de *Drag-and-Drop* integrada e ouvinte nativo de área de transferência (`paste` / `Ctrl+V`) para análise instantânea de prints.

---

## 🏗️ Arquitetura e Fluxo do Sistema

```text
[ Cliente (Navegador) ] 
       │
       ├──► POST /api/analysis/player (Busca por Nickname)
       │         └──► RiotApiClient / Gerador Dinâmico de Fallback
       │
       └──► POST /api/analysis/screenshot (Imagem Multimodal)
                 └──► GeminiApiClient (Visão OCR & Parsing)
                           │
                           ▼
             [ Modelo de IA Gemini com Fallback ]
                           │
        (Se online)        │        (Se sobrecarregado / HTTP 503)
      Dicas Personalizadas │       Modo de Contingência Transparente
                           ▼
             [ MatchAnalysisService ] ──► [ Banco PostgreSQL ]
                           │
                           ▼
                 [ Resposta JSON REST ]
✨ Principais Funcionalidades
Modos de Análise Duplos:

Por Apelido: Busca estatísticas do jogador e consulta o assistente de IA.

Visão Multimodal: Envie ou cole (Ctrl+V) um print de fim de partida ou do Tracker.gg para extração instantânea via IA.

Contingência Graciosa e Tolerância a Falhas:

Protege os usuários contra erros HTTP 502/503. Se os servidores do Google sofrerem alta demanda, o sistema ativa um modo de contingência de forma elegante, salvando o registro da partida no banco de dados enquanto fornece dicas essenciais e estruturadas com um selo de notificação transparente.

Histórico Persistente: Cada análise gerada é armazenada permanentemente em um banco de dados PostgreSQL via Spring Data JPA.

⚙️ Como Executar Localmente
Pré-requisitos
Java 17 Development Kit (JDK)

Instância do Banco de Dados PostgreSQL

Maven

Configuração do Ambiente
Clone o repositório e configure suas variáveis de ambiente no arquivo application.properties:

Properties
spring.datasource.url=jdbc:postgresql://localhost:5432/match_analyzer
spring.datasource.username=seu_usuario_db
spring.datasource.password=sua_senha_db

# Configuração da API Gemini
gemini.api.base-url=[https://generativelanguage.googleapis.com/v1beta](https://generativelanguage.googleapis.com/v1beta)
gemini.api.key=${GEMINI_API_KEY:mock_key}
gemini.api.model=gemini-3.5-flash
gemini.api.fallback-models=gemini-3.8-flash,gemini-flash-latest
Executando a Aplicação
Bash
mvn spring-boot:run
Acesse a aplicação no navegador em: http://localhost:8080

Desenvolvido com foco em padrões de backend corporativo e integração resiliente com IA.
