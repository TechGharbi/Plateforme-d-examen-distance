# Architecture cible - Plateforme d'examen à distance

## 1. Vue d'ensemble
Application **client / serveur TCP** en Java (Swing), organisée en trois couches :

| Couche | Rôle | Paquetages |
|---|---|---|
| Présentation | Interfaces Swing (étudiant, serveur, professeur, administrateur) | `ui.client`, `ui.server`, `ui.admin` |
| Métier et réseau | Protocole, serveur multi-threads, session d'examen, client réseau | `common`, `server`, `client` |
| Données | Accès SQL, sécurité, modèle | `storage`, `model` (+ fichier SQLite `examen.db`) |

**Déploiement** : une JVM « poste professeur » (serveur + interfaces + base `examen.db`) et une JVM « poste étudiant » par étudiant. Les postes communiquent uniquement par TCP (port 5000).

## 2. Paquetages et classes cibles
| Paquetage | Classe | Responsabilité |
|---|---|---|
| `common` | `Protocole` | Constantes et utilitaires des messages TCP (une ligne = un message). |
| `model` | `Presence`, `Etudiant`, `Question`, `ExamenDef`, `Resultat` | Objets du domaine (sans dépendance Swing ni réseau). |
| `storage` | `Database` | Seule classe qui exécute du SQL (SQLite/JDBC) : présences, sessions, étudiants, examen, résultats, configuration. Méthodes `synchronized`. |
| `storage` | `PresenceFileManager` | Façade d'accès aux présences (session courante / historique), migration de l'ancien `presences.txt`. |
| `storage` | `Securite` | Mot de passe du professeur (PBKDF2 + sel), codes d'accès aléatoires. |
| `server` | `ServeurExamen` | `ServerSocket`, thread d'acceptation, examen (minuteur), sessions de présence, annonces. |
| `server` | `ClientHandler` | Un thread par poste : authentification, présence, questions, réponses, résultats. |
| `server` | `SessionExamen` | Examen en cours : questions figées, réponses, correction (immédiate ou à la fin). |
| `server` | `ServerListener` | Interface d'événements : le serveur ne connaît aucune interface graphique. |
| `client` | `ClientSession` | Connexion TCP côté poste, un thread de lecture, messages poussés par le serveur via `Ecouteur`. |
| `ui.client` | `StudentDashboard`, `Composants` | Espace étudiant (menu latéral, QCM, minuteur, résultats) et composants dessinés. |
| `ui.server` | `ServerDashboard`, `ProfesseurFrame`, `PanneauEditeur`, `PanneauEtudiants`, `PanneauResultats`, `ConnexionProfesseur`, `Csv` | Pilotage du serveur et espace professeur. |
| `ui.admin` | `AdminDashboard`, `PresenceTableModel`, `FiltrePresences`, `Statistiques`, `ExcelExporter` | Consultation des présences, filtres, statistiques, export Excel. |

## 3. Protocole TCP (texte, UTF-8, une ligne par message)
| Sens | Message | Rôle |
|---|---|---|
| Client → Serveur | `AUTH\|matricule\|code` | Authentification (réponse `OK\|prénom\|NOM` ou `ERREUR\|...`) |
| Client → Serveur | présence (`matricule\|nom\|module\|date\|statut`) | Présence (nom, date et statut imposés par le serveur) |
| Client → Serveur | `QUESTION\|texte` | Question au professeur |
| Client → Serveur | `REPONSES\|fin\|r1,r2,...` | Réponses (`fin=1` : envoi définitif, correction immédiate) |
| Client → Serveur | `MES_RESULTATS`, `QUIT` | Résultats publiés / fin de session |
| Serveur → Client | `EXAM_INFO`, `EXAM_DEBUT`, `EXAM_QCM` / `EXAM_Q` / `EXAM_QFIN`, `EXAM_FIN` | Examen préparé, minuteur, questions (sans la bonne réponse), fin |
| Serveur → Client | `MESSAGE\|texte`, `NOTE\|score\|max` | Réponse ou annonce du professeur, note |

## 4. Concurrence
- Serveur : 1 thread d'acceptation + **1 thread par client** (`ClientHandler`) + 1 minuteur daemon (fin d'examen).
- Client : 1 thread de lecture (`ClientSession`), appels bloquants dans des `SwingWorker` ; l'interface n'est modifiée que dans l'EDT (`SwingUtilities.invokeLater`).
- `Database` : une connexion, méthodes `synchronized`.

## 5. Sécurité et règles métier
- Mot de passe professeur créé au premier lancement (empreinte PBKDF2 stockée, jamais le mot de passe).
- Seuls les étudiants inscrits se connectent (matricule + code) ; 5 échecs = connexion coupée ; un seul poste par matricule.
- Identité, date et statut de la présence sont fixés par le serveur.
- **Sessions de présence** : une session = un examen ; la présence d'un examen précédent est archivée, pas mélangée.
- **Correction immédiate** à l'envoi définitif ; les autres sont corrigés à la fin du temps (sans doublon).
- **Publication des notes** : choix du professeur (colonne `publie`).

## 6. Hors cible (à signaler dans le rapport)
- `client.ClientExamen` (client console) : obsolète depuis l'authentification obligatoire.
- `test.TestServeurConsole` : test temporaire de la phase 4.
- Pas encore : chiffrement des échanges (SSL/TLS), détection de fraude.
