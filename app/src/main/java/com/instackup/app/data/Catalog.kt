package com.instackup.app.data

/** Libellés français des fichiers de l'export, à partir de leur nom (toujours en anglais). */
enum class Section(val label: String) {
    LIKES("J'aime"), COMMENTS("Commentaires"), SAVED("Enregistrements"), STORIES("Interactions avec les stories"),
    PEOPLE("Comptes et relations"), CONTENT("Contenu"), VIEWED("Vu et recherché"), STATS("Statistiques"),
    PERSONAL("Informations personnelles"), SECURITY("Sécurité et connexions"), ADS("Publicité"), OTHER("Autres données"),
}

class Category(val key: String, val label: String, val section: Section)

object Catalog {
    const val COLLECTION_ITEMS = "saved_collection_items"
    val PEOPLE = listOf(
        "followers", "following", "close_friends", "blocked_profiles", "restricted_profiles", "pending_follow_requests",
        "recent_follow_requests", "recently_unfollowed_profiles", "removed_suggestions", "hide_story_from", "suggested_profiles_viewed",
        "profile_searches",
    )

    private val map: Map<String, Category> = listOf(
        Section.LIKES to "liked_posts=Publications aimées;liked_comments=Commentaires aimés;story_likes=Stories aimées",
        Section.COMMENTS to "post_comments=Commentaires sur des publications;reels_comments=Commentaires sur des Reels;hype=Commentaires sur des stories;comments_reported=Commentaires signalés",
        Section.SAVED to "saved_posts=Publications enregistrées;saved_collections=Collections;saved_collection_items=Contenu des collections;saved_music=Musiques enregistrées;saved_locations=Lieux enregistrés",
        Section.STORIES to "polls=Sondages;quizzes=Quiz;questions=Questions;emoji_sliders=Curseurs emoji;countdowns=Comptes à rebours;emoji_story_reactions=Réactions emoji;avatar_story_reactions=Réactions avatar;story_reaction_sticker_reactions=Réactions par sticker;instants_interactions=Réactions aux Instants;note_and_repost_interactions=Notes et republications",
        Section.PEOPLE to "followers=Abonnés;following=Abonnements;close_friends=Amis proches;blocked_profiles=Comptes bloqués;restricted_profiles=Comptes restreints;pending_follow_requests=Demandes envoyées en attente;recent_follow_requests=Demandes d'abonnement récentes;recently_unfollowed_profiles=Désabonnements récents;removed_suggestions=Suggestions supprimées;hide_story_from=Stories masquées à;following_hashtags=Hashtags suivis;synced_contacts=Contacts synchronisés;suggested_profiles_viewed=Profils suggérés vus;reels=Abonnements payants",
        Section.CONTENT to "reposts=Republications;other_content=Autre contenu;your_ownership_of_digital_items=Objets numériques;avatar_items=Objets d'avatar;event_reminders=Rappels d'événements",
        Section.VIEWED to "posts_viewed=Publications vues;videos_watched=Vidéos regardées;stories_viewed=Stories vues;profile_searches=Profils recherchés;word_or_phrase_searches=Mots recherchés;recent_searches=Recherches récentes;posts_you're_not_interested_in=Publications « pas intéressé »;posts_you're_interested_or_not_interested_in=Centres d'intérêt indiqués;profiles_you're_not_interested_in=Profils « pas intéressé »;your_topics=Tes sujets",
        Section.STATS to "insights_stories=Statistiques des stories;insights_posts=Statistiques des publications;audience_insights=Audience;content_interactions=Interactions;profiles_reached=Couverture;live_videos=Vidéos en direct",
        Section.PERSONAL to "personal_information=Profil;profile_changes=Modifications du profil;instagram_profile_information=Informations du compte;instagram_friend_map=Carte des amis;meta_account=Compte Meta;confirmed_emails=E-mails confirmés;confirmed_mobile_numbers=Numéros confirmés;possible_emails=E-mails possibles;profile_based_in=Localisation du profil;locations_of_interest=Lieux d'intérêt;device_camera_effects_support=Appareil photo;your_chat_information=Informations des discussions;notification_preferences=Préférences de notification;consents=Consentements",
        Section.SECURITY to "login_activity=Connexions;logout_activity=Déconnexions;profile_activity=Activité du compte;profile_privacy_changes=Changements de confidentialité;profile_status_changes=Changements de statut;signup_details=Inscription;last_known_location=Dernière position connue;your_meta_account_password_information=Mots de passe",
        Section.ADS to "advertisers_using_your_activity_or_information=Annonceurs utilisant tes infos;information_you've_submitted_to_advertisers=Infos envoyées aux annonceurs;ad_preferences=Préférences publicitaires;subscription_for_no_ads=Abonnement sans pub;ads_viewed=Pubs vues;in-app_message=Messages intégrés;your_activity_off_meta_technologies_settings=Activité hors Meta;expired_apps=Applications expirées",
        Section.OTHER to "eligibility=Éligibilité monétisation;gifts=Cadeaux;monetization_data=Monétisation;checkout_payment_information=Paiement;your_information_download_requests=Demandes de téléchargement;your_link_history_settings=Historique des liens",
    ).flatMap { (s, l) -> l.split(';').map { val (k, v) = it.split('='); Category(k, v, s) } }.associateBy { it.key }

    fun of(key: String): Category =
        map[key] ?: Category(key, key.replace('_', ' ').replaceFirstChar { it.uppercase() }, Section.OTHER)

    /** « followers_1.html » → « followers » */
    fun keyOf(path: String): String {
        val base = path.substringAfterLast('/').substringBeforeLast('.').replace(Regex("_\\d+$"), "")
        return if ("past_instagram_insights/" in path && base in setOf("stories", "posts")) "insights_$base" else base
    }

    /** Libellés de champs traduits quand on les connaît ; sinon le texte original de l'export. */
    private val fields = mapOf(
        "username" to "Nom d'utilisateur", "name" to "Nom", "caption" to "Légende", "url" to "Lien", "time" to "Date",
        "comment" to "Commentaire", "media owner" to "Auteur du contenu", "update time" to "Mis à jour", "question" to "Question",
        "answer" to "Réponse", "type" to "Type", "title" to "Titre", "artist" to "Artiste", "accounts reached" to "Comptes touchés",
        "impressions" to "Impressions", "replies" to "Réponses", "shares" to "Partages", "reactions" to "Réactions",
        "profile visits" to "Visites du profil", "likes" to "J'aime", "comments" to "Commentaires", "saves" to "Enregistrements",
        "creation timestamp" to "Créé le", "ip address" to "Adresse IP", "user agent" to "Appareil", "language code" to "Langue",
        "changed" to "Modifié", "previous value" to "Ancienne valeur", "new value" to "Nouvelle valeur", "change date" to "Date",
        "first name" to "Prénom", "last name" to "Nom", "contact information" to "Coordonnées", "gender" to "Genre",
        "date of birth" to "Date de naissance", "private account" to "Compte privé", "city" to "Ville", "country" to "Pays",
        "region" to "Région", "email address" to "E-mail", "phone number" to "Téléphone", "last login" to "Dernière connexion",
        "search query" to "Recherche", "search" to "Recherche", "follows" to "Abonnements", "owner" to "Auteur", "hashtags" to "Hashtags",
        "media" to "Média", "place" to "Lieu", "author" to "Auteur", "privacy" to "Confidentialité", "bio" to "Bio",
    )

    fun field(label: String): String = fields[label.lowercase()] ?: label
}
