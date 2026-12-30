# Bornes Smart et Zoé

> **Cette application est destinée uniquement aux conducteurs d'une smart EQ fortwo (chargeur 22 kW) et d'une Renault Zoé.** Ce n'est pas une application générale sur les bornes : des relevés d'autres voitures fausseraient l'étude.

Application Android gratuite, libre et sans publicité : les conducteurs de **smart EQ fortwo et de Renault Zoé** signalent en deux touches si une borne belge a chargé ou non leur voiture (selon des relevés de terrain, certaines voitures refusent de charger sur des bornes raccordées à un réseau 3×230 V sans neutre : hypothèse de travail, cause non prouvée).

## Installer l'application (Android)

1. Sur votre téléphone Android, ouvrez la **[dernière version](https://github.com/stabilo3k/bornes-smart-zoe/releases/latest)**.
2. Descendez jusqu'à « Assets » et touchez le fichier **`BornesSmartZoe-….apk`** pour le télécharger.
3. Ouvrez le fichier téléchargé. Android demande d'autoriser l'installation depuis ce navigateur : acceptez (« Installer des applications inconnues »), puis touchez « Installer ».
4. Au premier lancement, choisissez votre voiture. Les relevés sont sans nom ni plaque (identifiant aléatoire, pseudonyme).

*English: open the [latest release](https://github.com/stabilo3k/bornes-smart-zoe/releases/latest) on your Android phone, download the `.apk` under "Assets", open it and allow installation from this browser. A listing on F-Droid has been requested.*

---

Contexte : une partie du réseau belge est en 3×230 V sans neutre. Selon des relevés de terrain, certaines voitures ne chargent alors pas ; c'est une hypothèse de travail, la cause exacte n'est pas prouvée. Aucune base publique n'indique le neutre ; l'information vient de relevés de terrain.

État : version 1.3.18 (corrections de l'annulation, de l'enregistrement et de l'envoi ; carte sans exigence Vulkan ; le serveur flamand n'est interrogé que si vous l'activez ; fonctions de la 1.3.11). Deux gros boutons « Ça charge » / « Ne charge pas » : l'app prend la position GPS, retrouve la borne (listes intégrées de Belgique et de Bruxelles, données ouvertes flamandes, OpenStreetMap), demande confirmation et enregistre. Carte colorée par voiture, fiches de borne (adresse, source, points, prises, téléphone d'assistance, boutons Appeler et Formulaire de contact pour prévenir l'exploitant), pannes et états (dont « Panne réglée »), bouton « Sticker sur la borne » (constat visuel du sticker collé sur la borne, jamais compté dans le verdict), lecture du QR de la borne (sur le téléphone, aucune image gardée), anneaux « à essayer » (violet, bornes classées 400 V par Bruxelles Mobilité) et « indice défavorable » (gris : borne citée dans la liste « 230 V » transmise par un exploitant, données du 16/11/2026 ; source dans `DATA-LICENCE.md`) : des hypothèses du projet, non mesurées, que l'exploitant n'a pas formulées (la version 1.3.16 affiche encore « probablement non compatible »). Filtre « nouvelles bornes », Urgence batterie, FAQ sourcée avec sommaire, écran « À propos », mode démo (position fictive, rien n'est enregistré) et mode essai (rien n'est envoyé), export et import de vos relevés, mise à jour automatique des listes de bornes (dossier `data/`). Relevés partagés (identifiant aléatoire, pseudonyme) sur un serveur Supabase : installation décrite dans `docs/LISEZ-MOI-SQL.md`. Si le serveur s'arrête, l'application continue de fonctionner hors ligne.

## Limites

Application fournie sans garantie (licence GPL). Les relevés et les estimations sont des indications, jamais une promesse : vous restez seul juge de votre trajet et de votre recharge. À consulter voiture garée.

## Réclamation (exploitants, propriétaires de bornes, personnes concernées)

Vous exploitez ou possédez une borne citée, ou une information vous concerne : vous pouvez demander une correction, un complément ou un retrait.

1. Écrivez par la page « Issues » de ce dépôt, sans donnée personnelle ni document confidentiel : un contact privé vous est alors proposé.
2. Indiquez la borne (nom, adresse ou identifiant affiché), ce qui est contesté (relevé, état, indice, nom, numéro, position), ce que vous demandez et à quel titre vous écrivez.
3. Accusé de réception sous 7 jours. En cas d'erreur manifeste, de donnée personnelle ou de borne privée, la ligne est masquée dès l'accusé de réception, le temps de l'examen.
4. Réponse motivée sous 30 jours : correction, retrait (serveur et archive publique, par la liste d'exclusion) ou maintien avec l'explication. Un relevé exact et daté n'est pas retiré au seul motif qu'il déplaît ; il peut être complété.
5. Vous pouvez faire ajouter une courte précision factuelle (par exemple « borne remplacée en telle année »), datée et avec son auteur, à l'archive publique.
6. Limites : les copies déjà faites par des tiers sous licence ouverte ne peuvent pas être rappelées ; les versions déjà installées affichent la correction à leur prochaine mise à jour des données.

Le projet est bénévole et indépendant ; il ne juge ni les bornes ni leurs exploitants : il rapporte, selon des relevés de terrain, si deux modèles de voiture y ont chargé.

## Captures d’écran

Mode démo (position fictive sur la Grand-Place ; aucun relevé personnel). Fonds de carte © contributeurs OpenStreetMap, OpenFreeMap, MapLibre. Certaines captures montrent une version de test antérieure à la 1.3.11 (numéro dans le coin) ; l’écran est identique.

<p><img src="docs/screenshots/01-carte.png" width="180" alt="Carte de Bruxelles, anneaux violets et pointillés gris"> <img src="docs/screenshots/02-borne-violet.png" width="180" alt="Fiche d’une borne à anneau violet : indice favorable, hypothèse non vérifiée"> <img src="docs/screenshots/09-legende.png" width="180" alt="Légende de la carte"> <img src="docs/screenshots/10-borne-grise.png" width="180" alt="Fiche d’une borne à anneau gris : indice défavorable, hypothèse"> <img src="docs/screenshots/03-sticker.png" width="180" alt="Sticker vu sur la borne : choix vert, blanc, bleu"> <img src="docs/screenshots/04-qr.png" width="180" alt="Lecture du QR de la borne (rien n’est enregistré)"> <img src="docs/screenshots/05-urgence.png" width="180" alt="Urgence batterie : classement par indices"> <img src="docs/screenshots/06-bornes-affichees.png" width="180" alt="Fenêtre « Bornes affichées »"> <img src="docs/screenshots/07-faq.png" width="180" alt="FAQ avec sommaire"> <img src="docs/screenshots/08-info.png" width="180" alt="Fenêtre ⓘ : mises à jour et données"></p>


Licence : GPL-3.0-or-later (fichier `LICENSE`). Compilation : `gradle assembleRelease` (Gradle 8.10.2 et JDK 17, pas de wrapper dans le dépôt ; Android 8 ou plus, téléphones 64 bits) ; la signature de publication se passe par `-PBN_KEYSTORE=... -PBN_PROPS=...` (clé hors dépôt).

Sources de données : © contributeurs OpenStreetMap (ODbL), OpenFreeMap, Bruxelles Mobilité (CC BY 4.0 ; source Paradigm / Eco-Movement), Service public de Wallonie (CC BY 4.0), liste « 230 V » de TotalEnergies / Charging Belgium (données du 16/11/2026, réutilisation autorisée par écrit), « Bron: Departement Mobiliteit en Openbare Werken » / Eco-Movement (Open Data Vlaanderen). Détails : `DATA-LICENCE.md`.

Aucun nom, plaque, numéro de châssis ni position d'utilisateur dans ce dépôt ; les relevés portent un identifiant aléatoire (pseudonyme), jamais l'identifiant du téléphone. La publication de l'archive communautaire (`data/archive-communaute/`) est suspendue depuis le 02/12/2026 tant que moins de 5 personnes ont contribué (la collecte continue ; voir `PRIVACY.md`). Politique de confidentialité (FR/EN/NL) : [`PRIVACY.md`](PRIVACY.md). Questions, remarques ou demande d'effacement : page « Issues » de ce dépôt. En cas de différence avec la FAQ de la version 1.3.11 de l'application (qui dit « supprimé après 3 ans » sans citer l'archive publique), `PRIVACY.md` fait foi : l'archive publique cumulative n'est pas purgée.

Source du code : le dossier `app/` de chaque release correspond au code de la **version 1.3.18** (tag `v1.3.18`, commit f179e27 ; la 1.3.16 : commit dcf2f96 ; la 1.3.15 : commit 87b5c6a ; la 1.3.14 : commit ab9496b ; la 1.3.12 : commit 2f197c0 ; la 1.3.11 : commit b9f8730) ; les releases 1.3.2 à 1.3.6 ont été publiées avec un `app/` resté à la 1.3.1 (voir la note de chacune).

Projet indépendant, sans lien avec smart, Mercedes-Benz, Renault ni avec les exploitants et fabricants de bornes cités. Les marques et les noms d'exploitants appartiennent à leurs titulaires ; ils ne servent qu'à dire à quelles voitures l'application s'adresse et où se trouvent les bornes.
