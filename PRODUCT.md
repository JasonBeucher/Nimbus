# Product

<!-- impeccable:product-schema 1 -->

## Platform

web

## Users
Le propriétaire de Nimbus et sa copine. Usage privé, à la maison et en déplacement via le VPN : sur la TV (télécommande), sur PC et sur iPhone.

## Product Purpose
Nimbus est une interface privée pour la bibliothèque Jellyfin du foyer : regarder, reprendre, découvrir et demander des films et séries, avec la finition d'un service de streaming. Réussir, c'est qu'on ouvre Nimbus plutôt qu'une appli de streaming du commerce.

## Positioning
Une interface faite pour deux personnes et leur propre bibliothèque, sur leur propre serveur : aucun tiers, aucun compte, et des fonctions taillées pour eux (demandes Radarr/Sonarr, recommandations par IA locale, sous-titres externes).

## Operating Context
- Serveur sur Unraid (192.168.1.11), servi en HTTPS par Caddy sous https://nimbus.spookiss.fr, joignable seulement à la maison ou via le VPN WireGuard de la Freebox.
- Appareils : PC, iPhone, Freebox Player POP et Fire TV (appli Android TV de Nimbus), et un ancien Galaxy S20 FE branché sur un écran comme box TV, avec un launcher maison.
- À la TV, tout se pilote à la télécommande : flèches, OK, Retour, Home et touches média.

## Capabilities and Constraints
- Interface en français.
- Pas de mot de passe : la sécurité repose sur le réseau (maison ou VPN).
- Lecture via le proxy de flux de Nimbus devant Jellyfin ; images via /img.
- Les vieux Android TV (Android 7.1 à 13) doivent rester pris en charge.
- Le launcher de la box S20 FE affiche l'image à la une de la tuile sélectionnée : les films de Nimbus pour Nimbus, une ambiance pour les applis sans contenu accessible (OwnTube demande un compte).

## Brand Commitments
- Nom : Nimbus. Logo : le « n » en forme de nuage, en dégradé pervenche (#b3c6ff → #7f96ee), sur la nuit #0b1020 ; mot-symbole « nimbus » (le « n » suivi de « imbus » en blanc cassé #f6f3ed). Il sert d'icône et de bannière TV aux applis Android.
- Le launcher de la box reprend la mise en page de l'accueil Apple TV, référence choisie par l'utilisateur (image plein écran, dock givré, rangée suivante qui dépasse) ; jamais de logo, d'icône ni de police d'Apple : les tuiles sont les vraies images des applis.

## Evidence on Hand
- Contenu réel servi par /api/home : films et séries à la une (images de fond, logos, résumés), « Reprendre la lecture », rangées par genre.
- Aucune donnée de démonstration à inventer : tout vient de la bibliothèque.

## Product Principles
1. La télécommande d'abord : chaque écran se comprend et se pilote à dix pas, avec des flèches et OK.
2. La bibliothèque est la vedette : les images des films portent l'interface, l'interface s'efface.
3. Privé par construction : rien ne sort de la maison sans raison.
4. Pensé pour deux : reprendre là où on s'est arrêté compte plus que l'exhaustivité.
