# Plateforme d'examen à distance

**Application Java de gestion et de passage d'examens en ligne basée sur une architecture Client-Serveur.**

## Aperçu de l'interface

### Tableau de bord étudiant

![Interface étudiant](rapport/interface_etudient.png)

## Présentation

Ce projet consiste à développer une plateforme d'examen à distance permettant aux enseignants de gérer les examens et aux étudiants de passer leurs évaluations en ligne.

L'application utilise une architecture Client-Serveur avec communication TCP, programmation multi-thread et stockage des données dans une base SQLite.

## Fonctionnalités principales

### Espace étudiant
- Authentification et accès personnalisé.
- Consultation et passage des examens QCM.
- Chronomètre synchronisé avec le serveur.
- Sauvegarde automatique des réponses.
- Consultation des notes et des résultats.
- Suivi de la progression.

### Espace professeur
- Création et gestion des examens et des questions.
- Importation et exportation des questions CSV.
- Gestion des étudiants et des codes d'accès.
- Suivi des connexions en temps réel.
- Communication avec les étudiants.
- Correction automatique et consultation des résultats.

### Espace administrateur
- Gestion et consultation des présences.
- Recherche et filtrage des étudiants.
- Statistiques de présence.
- Exportation des données en Excel et CSV.

## Architecture et technologies

Le projet repose sur trois couches principales :

- **Présentation :** interfaces graphiques Java Swing.
- **Communication et logique métier :** Sockets TCP et Multi-threading.
- **Persistance :** SQLite et JDBC.

**Technologies utilisées :**

| Technologie | Utilisation |
|---|---|
| Java JDK 24 | Développement |
| Java Swing | Interfaces graphiques |
| TCP Sockets | Communication réseau |
| Multi-threading | Connexions simultanées |
| SQLite / JDBC | Gestion des données |
| PBKDF2 | Hachage des mots de passe |
| CSV / Excel | Importation et exportation |

## Installation et exécution

### Prérequis
- Java JDK 24
- SQLite JDBC
- Git

### Cloner le projet

```bash
git clone <URL_DU_DEPOT>
cd Plateforme-Examen-Distance
```

### Compiler le projet

```powershell
javac -encoding UTF-8 -cp "lib\sqlite-jdbc-3.46.1.3.jar" -d bin `
src\common\*.java src\model\*.java src\storage\*.java `
src\server\*.java src\client\*.java `
src\ui\admin\*.java src\ui\client\*.java src\ui\server\*.java
```

### Lancer le serveur

```powershell
java -cp "bin;lib\sqlite-jdbc-3.46.1.3.jar" ui.server.ServerDashboard
```

### Lancer le client étudiant

```powershell
java -cp "bin;lib\sqlite-jdbc-3.46.1.3.jar" ui.client.StudentDashboard
```

Le serveur utilise le port TCP **5000**.

## Tests et validation

Les principaux scénarios testés :

- Authentification des utilisateurs.
- Connexions simultanées de plusieurs étudiants.
- Communication entre professeur et étudiants.
- Gestion des présences.
- Sauvegarde automatique des réponses.
- Correction des examens et calcul des notes.
- Persistance des données SQLite.
- Exportation des résultats.

## Objectifs pédagogiques

Ce projet permet de mettre en pratique :

- La programmation réseau et les Sockets TCP.
- L'architecture Client-Serveur.
- La programmation concurrente et le Multi-threading.
- La gestion des bases de données.
- La sécurité et la persistance des données.
- Le développement d'interfaces graphiques avec Java Swing.

---

**Projet académique – Programmation Réseau**  
**USTHB – Master 2 Informatique Visuelle**
