# 🏛️ Enterprise Online Complaint Management System (Java / Spring Boot)

An industry-oriented backend REST API and interactive web portal built with **Java 17**, **Spring Boot**, and **AI-assisted issue categorization** to streamline ticket lifecycles, triage, and role-based workflows for enterprise service desks.

---

## 🌟 Key Features

* **Role-Based Access Control (RBAC):** Distinct permissions and UI views for `USER` (Students/Clients) and `ADMIN` (Support Agents).
* **AI-Assisted Issue Triage:** Built-in smart categorization engine that analyzes complaint titles in real time to recommend categories and urgency priorities.
* **Deterministic Ticket State Machine:** Enforces valid lifecycle transitions (`OPEN` ➔ `IN_PROGRESS` ➔ `RESOLVED` ➔ `CLOSED`).
* **Stateless Token Authentication:** Secure session management using custom headers (`X-Auth`).
* **Thread-Safe In-Memory Architecture:** Safe concurrent request processing powered by `ConcurrentHashMap` and `AtomicLong` sequence generators.
* **Interactive Single-Page UI Dashboard:** Bootstrap-powered responsive frontend for quick testing and visual demonstrations.

---

## 📐 Project Architecture & Workflow

```text
[ Client / Web Dashboard ]
           │
           ▼  (REST API / JSON Payload)
┌─────────────────────────────────────────────────────────────┐
│                      SPRING BOOT ENGINE                     │
│                                                             │
│   ┌──────────────────┐          ┌───────────────────────┐   │
│   │ REST Controllers │ ───────► │ Validation & Security │   │
│   └──────────────────┘          └───────────────────────┘   │
│            │                                │               │
│            ▼                                ▼               │
│   ┌──────────────────┐          ┌───────────────────────┐   │
│   │  Business Logic  │ ───────► │ Thread-Safe Data Store│   │
│   │  & State Machine │          │  (ConcurrentHashMap)  │   │
│   └──────────────────┘          └───────────────────────┘   │
└─────────────────────────────────────────────────────────────┘