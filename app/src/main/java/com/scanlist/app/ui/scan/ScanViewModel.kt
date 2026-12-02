package com.scanlist.app.ui.scan

import androidx.annotation.StringRes
import androidx.camera.core.ImageAnalysis
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scanlist.app.R
import com.scanlist.app.data.db.entity.ReferenceEntryEntity
import com.scanlist.app.data.db.entity.RegexRuleEntity
import com.scanlist.app.data.db.entity.ScanItemEntity
import com.scanlist.app.data.prefs.SettingsDataStore
import com.scanlist.app.data.repository.CompareRepository
import com.scanlist.app.data.repository.FolderRepository
import com.scanlist.app.data.repository.RegexSaveResult
import com.scanlist.app.data.repository.RegexRuleRepository
import com.scanlist.app.data.repository.ScanRecordResult
import com.scanlist.app.data.repository.ScanRepository
import com.scanlist.app.data.repository.TrackingRepository
import com.scanlist.app.domain.compare.CompareEngine
import com.scanlist.app.domain.compare.CompareOutcome
import com.scanlist.app.domain.model.MovementKind
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.domain.names.AssignedName
import com.scanlist.app.domain.regex.RegexRuleEngine
import com.scanlist.app.domain.scan.RememberedFormula
import com.scanlist.app.domain.scan.ScanMemory
import com.scanlist.app.domain.scan.ScanMemoryResolver
import com.scanlist.app.domain.tracking.StockArticle
import com.scanlist.app.domain.tracking.StockEngine
import com.scanlist.app.domain.tracking.StockOutcome
import com.scanlist.app.scanner.BarcodeAnalyzer
import com.scanlist.app.scanner.ConsensusCandidate
import com.scanlist.app.scanner.DetectedCode
import com.scanlist.app.scanner.DetectedNfcTag
import com.scanlist.app.scanner.OcrAnalyzer
import com.scanlist.app.scanner.ScanConsensus
import com.scanlist.app.scanner.ScanDebouncer
import com.scanlist.app.scanner.ScanFeedback
import com.scanlist.app.ui.navigation.Routes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

/** Derniere issue de capture, affichee en bandeau au-dessus de la liste. */
sealed interface ScanEvent {
    data class Saved(val value: String) : ScanEvent
    data class Duplicate(val value: String) : ScanEvent

    /** Comparaison : la valeur figurait dans la reference et passe au vert. */
    data class Matched(val value: String) : ScanEvent

    /** Comparaison : entree deja passee au vert lors d'un passage precedent. */
    data class AlreadyMatched(val value: String) : ScanEvent

    /** Comparaison : valeur etrangere a la liste, jamais enregistree. */
    data class OutOfList(val value: String) : ScanEvent

    /**
     * Suivi : [count] articles viennent de partir au nom en cours. [value] est le numero
     * quand il n'y en a qu'un ; au-dela, l'ecran n'affiche que le nombre.
     */
    data class Perceived(val value: String, val count: Int) : ScanEvent

    /** Suivi : [count] articles viennent de rentrer en stock. */
    data class Reintegrated(val value: String, val count: Int) : ScanEvent

    /**
     * Message fixe. Le ViewModel porte l'identifiant de ressource et non le texte :
     * la traduction reste dans strings.xml, seul endroit ou l'interface est redigee.
     */
    data class Notice(@StringRes val messageRes: Int) : ScanEvent

    /** Message dynamique : erreur camera, detail d'une formule invalide. */
    data class Error(val message: String) : ScanEvent
}

/** Un mouvement pose pendant ce scan du suivi : ce que montre le tiroir. */
data class TrackedMovement(
    /** Rang dans ce scan : cle stable de la liste, un meme article pouvant y revenir. */
    val order: Int,
    val value: String,
    val name: String,
    val at: Long,
)

/**
 * Un numero lu en perception et absent du dossier, en attente de la reponse de
 * l'utilisateur : il n'entre dans le dossier que sur confirmation (decision 38).
 */
data class PendingAddition(
    val value: String,
    val symbology: String?,
    /** La personne en cours au moment de la lecture : c'est a elle que partira l'article. */
    val name: String,
    val at: Long,
)

/**
 * Orchestration du scan a la chaine, pour les quatre modes.
 *
 * Le chemin critique est court par construction : l'analyseur (ou le callback NFC)
 * remonte les valeurs lues, le debouncer ecarte les repetitions, l'ecriture part sur
 * le scope du ViewModel et la source de capture n'est jamais suspendue.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ScanViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val scanRepository: ScanRepository,
    private val folderRepository: FolderRepository,
    private val regexRuleRepository: RegexRuleRepository,
    private val compareRepository: CompareRepository,
    private val trackingRepository: TrackingRepository,
    private val settings: SettingsDataStore,
    private val feedback: ScanFeedback,
) : ViewModel() {

    val mode: ScanMode = ScanMode.fromNameOrNull(savedStateHandle[Routes.ARG_MODE])
        ?: ScanMode.QR_CODE

    /** Session de comparaison ciblee, ou [Routes.NO_ID] pour un scan de dossier. */
    val sessionId: Long = savedStateHandle[Routes.ARG_SESSION_ID] ?: Routes.NO_ID

    /**
     * Trois contextes pour un seul ecran camera.
     *
     * Le pipeline de capture est rigoureusement le meme — memes analyseurs, meme
     * anti-rafale, meme editeur de formule OCR — seule la destination change : une
     * ligne de plus dans un dossier, un verdict face a une liste de reference, ou un
     * mouvement d'article dans le suivi d'un dossier.
     */
    val isCompare: Boolean = sessionId > 0

    /**
     * Sens du suivi (decision 38), ou null hors du suivi. En perception, chaque article
     * lu part au nom en cours ; en reintegration, il rentre en stock.
     */
    val tracking: MovementKind? = MovementKind.fromNameOrNull(savedStateHandle[Routes.ARG_TRACKING])

    val isTracking: Boolean = tracking != null

    /**
     * Vrai quand cet ecran a une formule a montrer : toujours en OCR, ou rien ne se lit
     * sans elle ; pour les codes, seulement en remplissant un dossier (filtre de
     * conformite). Le suivi et la comparaison lisent les codes tels quels, et le NFC
     * n'a pas de formule.
     */
    val hasFormula: Boolean =
        mode == ScanMode.OCR || (mode != ScanMode.NFC && !isCompare && !isTracking)

    private val initialFolderId: Long = savedStateHandle[Routes.ARG_FOLDER_ID] ?: Routes.NO_ID

    /**
     * Nom deja en cours quand l'ecran se rouvre dans un autre mode (decision 40) :
     * changer de mode au milieu d'une perception ne redemande pas pour qui.
     */
    private val initialHolder: String? = savedStateHandle.get<String>(Routes.ARG_HOLDER)
        ?.let(AssignedName::normalize)
        ?.takeIf { tracking == MovementKind.PERCEPTION }

    /**
     * Dossier alimente. Vaut [Routes.NO_ID] tant que rien n'a ete capture dans un
     * nouveau scan : creer le dossier au premier code evite de laisser derriere soi
     * une liste vide chaque fois qu'on ouvre l'ecran par erreur.
     */
    private val folderIdState = MutableStateFlow(initialFolderId)
    val folderId: StateFlow<Long> = folderIdState.asStateFlow()

    private val folderNameState = MutableStateFlow<String?>(null)
    val folderName: StateFlow<String?> = folderNameState.asStateFlow()

    private val lastEventState = MutableStateFlow<ScanEvent?>(null)
    val lastEvent: StateFlow<ScanEvent?> = lastEventState.asStateFlow()

    private val torchState = MutableStateFlow(false)
    val torch: StateFlow<Boolean> = torchState.asStateFlow()

    val items: StateFlow<List<ScanItemEntity>> = folderIdState
        .flatMapLatest { id ->
            if (id <= 0) flowOf(emptyList()) else scanRepository.observeItems(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // ---------------------------------------------------------- Comparaison

    private val sessionNameState = MutableStateFlow<String?>(null)
    val sessionName: StateFlow<String?> = sessionNameState.asStateFlow()

    /**
     * Liste de reference et son etat colore, lus depuis la base et non depuis le
     * moteur en memoire.
     *
     * Une seule source de verite pour l'affichage : ce que l'ecran montre est ce qui
     * est reellement enregistre. Un verdict rendu mais non persiste ne doit pas
     * apparaitre en vert.
     */
    val references: StateFlow<List<ReferenceEntryEntity>> =
        (if (isCompare) compareRepository.observeReferences(sessionId) else flowOf(emptyList()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Moteur de la session, charge une fois puis conserve.
     *
     * Il tranche en memoire, sans requete : le scan a la chaine ne peut pas se
     * permettre un aller-retour SQLite entre deux codes.
     */
    private var engine: CompareEngine? = null

    /** Serialise l'acces au moteur, qui n'est pas concu pour l'acces concurrent. */
    private val compareMutex = Mutex()

    // ---------------------------------------------------------------- Suivi

    private val holderState = MutableStateFlow(initialHolder)

    /**
     * La personne qui percoit. Le nom est obligatoire (regle de l'utilisateur) : tant
     * qu'il n'est pas donne, aucune lecture ne compte.
     */
    val holder: StateFlow<String?> = holderState.asStateFlow()

    private val askingHolderState =
        MutableStateFlow(tracking == MovementKind.PERCEPTION && initialHolder == null)

    /**
     * La fenetre du nom est ouverte : a l'entree d'une perception, puis a chaque
     * « Changer ». Le nom vient d'abord, les scans s'enchainent ensuite sans retoucher
     * l'ecran (choix de l'utilisateur).
     */
    val askingHolder: StateFlow<Boolean> = askingHolderState.asStateFlow()

    /** Les noms deja connus, proposes dans la fenetre du nom. */
    val knownNames: StateFlow<List<String>> =
        (if (isTracking) scanRepository.observeAssignedNames() else flowOf(emptyList()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val trackedState = MutableStateFlow<List<TrackedMovement>>(emptyList())

    /** Les mouvements poses pendant ce scan, le plus recent en tete. */
    val tracked: StateFlow<List<TrackedMovement>> = trackedState.asStateFlow()

    private val pendingAdditionState = MutableStateFlow<PendingAddition?>(null)

    /**
     * Numero absent du dossier, lu en perception : la fenetre de confirmation est
     * ouverte, et rien d'autre ne se lit tant qu'elle l'est.
     */
    val pendingAddition: StateFlow<PendingAddition?> = pendingAdditionState.asStateFlow()

    /**
     * Vrai quand une lecture peut devenir un mouvement. Volatile : ecrit depuis le
     * thread UI, lu depuis le thread d'analyse, qui s'arrete la sans rien calculer.
     */
    @Volatile
    private var trackingOpen =
        tracking == MovementKind.REINTEGRATION || (tracking == MovementKind.PERCEPTION && initialHolder != null)

    /**
     * L'etat du stock du dossier, charge une fois puis conserve : comme le moteur de
     * comparaison, il tranche en memoire, sans requete entre deux articles.
     */
    private var stock: StockEngine? = null

    /** Serialise l'acces au stock, qui n'est pas concu pour l'acces concurrent. */
    private val stockMutex = Mutex()

    // ------------------------------------------------------------------ OCR

    private val patternState = MutableStateFlow("")
    val pattern: StateFlow<String> = patternState.asStateFlow()

    private val groupIndexState = MutableStateFlow(0)
    val groupIndex: StateFlow<Int> = groupIndexState.asStateFlow()

    private val groupCountState = MutableStateFlow(0)
    val groupCount: StateFlow<Int> = groupCountState.asStateFlow()

    private val validationState =
        MutableStateFlow<RegexRuleEngine.Validation>(RegexRuleEngine.Validation.Invalid(""))
    val validation: StateFlow<RegexRuleEngine.Validation> = validationState.asStateFlow()

    /**
     * En OCR, la capture est armee explicitement.
     *
     * Sans cela, une formule en cours de frappe ("\\d" par exemple) remplirait la liste
     * de dizaines de valeurs parasites avant meme d'etre terminee. Les modes QR et
     * code-barres n'ont pas ce risque : ils demarrent armes.
     */
    private val capturingState = MutableStateFlow(mode != ScanMode.OCR)
    val capturing: StateFlow<Boolean> = capturingState.asStateFlow()

    private val activeRuleIdState = MutableStateFlow<Long?>(null)
    val activeRuleId: StateFlow<Long?> = activeRuleIdState.asStateFlow()

    val savedRules: StateFlow<List<RegexRuleEntity>> = regexRuleRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Formule compilee, mise a jour a chaque frappe.
     *
     * Volatile : ecrite depuis le thread UI, lue depuis le thread d'analyse. La
     * recompiler a chaque frame couterait plus cher que la reconnaissance elle-meme.
     */
    @Volatile
    private var compiledRegex: Regex? = null

    /** Reveille l'ecriture de la formule retenue ; une seule valeur en attente suffit. */
    private val formulaChanges = Channel<Unit>(Channel.CONFLATED)

    private val memoryReadyState = MutableStateFlow(false)

    /**
     * Faux tant que l'ouverture n'a pas remis la formule retenue : la remettre ne doit
     * pas compter comme un changement a retenir. Lisible des tests, qui attendent la
     * fin de l'ouverture avant de juger.
     */
    internal val memoryReady: StateFlow<Boolean> = memoryReadyState.asStateFlow()

    private val debouncer = ScanDebouncer()

    /**
     * Validation par consensus, avant le verrou anti-rebond du debouncer.
     *
     * Seuil plus haut en OCR : le bruit par frame y est plus eleve qu'en decodage
     * optique pur, et le cout d'une lecture supplementaire reste faible. La garde
     * d'ambiguite est activee partout sauf en mode Code 2D, dont les quatre formats
     * (QR Code, PDF417, Data Matrix, Aztec) portent tous une correction d'erreur
     * Reed-Solomon qui rend une mauvaise lecture pratiquement impossible — l'activer
     * quand meme sur les codes-barres a checksum (EAN, UPC, Code 128) ne coute rien,
     * elle ne s'y declenche simplement jamais.
     *
     * Hors de portee de cette instance : le mode NFC (pas de bruit optique, le
     * debouncer seul suffit) et la fonction Comparer (portee validee par
     * l'utilisateur pour la premiere version — la fausse alarme "hors liste" sur une
     * frame isolee y subsiste).
     *
     * Le suivi, lui, y passe (decision 38, accord explicite de l'utilisateur) : un
     * mouvement pose sur le mauvais numero resterait dans un journal qui ne s'efface pas.
     */
    private val consensus = ScanConsensus(
        threshold = if (mode == ScanMode.OCR) CONSENSUS_THRESHOLD_OCR else CONSENSUS_THRESHOLD_CODE,
        ambiguityGuard = mode != ScanMode.QR_CODE,
    )

    private val consensusProgressState = MutableStateFlow(0f)

    /** Avancement du consensus en cours, pour le remplissage du reticule. */
    val consensusProgress: StateFlow<Float> = consensusProgressState.asStateFlow()

    /** Serialise la creation paresseuse du dossier entre deux frames concurrentes. */
    private val folderMutex = Mutex()

    /**
     * Analyseur unique pour toute la duree de l'ecran : recreer le client ML Kit a
     * chaque recomposition relancerait le chargement du modele.
     *
     * Null en NFC : ce mode ne lit pas le flux camera, la lecture est evenementielle
     * (voir `NfcScanSurface`, pilote par `NfcAdapter.enableReaderMode`).
     *
     * Cree au premier besoin, quand l'ecran se dessine : le ViewModel se construit
     * ainsi sans ML Kit, et les tests peuvent l'ouvrir dans les quatre modes.
     */
    private val analyzerHolder = lazy<ImageAnalysis.Analyzer?> {
        when (mode) {
            ScanMode.OCR -> OcrAnalyzer(isActive = { capturingState.value }, ::onTextRecognized)
            ScanMode.QR_CODE, ScanMode.BARCODE -> BarcodeAnalyzer(mode, ::onCodesDetected)
            ScanMode.NFC -> null
        }
    }
    val analyzer: ImageAnalysis.Analyzer? by analyzerHolder

    init {
        viewModelScope.launch {
            settings.setLastScanMode(mode)
            // Ce que la cible a retenu (decision 40) : le sien d'abord ; pour une
            // comparaison qui n'a pas encore sa formule, celui de son dossier d'origine.
            var own: ScanMemory? = null
            var inherited: ScanMemory? = null
            if (isCompare) {
                sessionNameState.value = compareRepository.getSession(sessionId)?.name
                val memory = compareRepository.scanMemory(sessionId)
                own = memory.own
                inherited = memory.sourceFolder
                // Charge des l'ouverture : le premier code ne doit pas attendre la
                // lecture de la liste de reference.
                ensureEngine()
            }
            if (initialFolderId > 0) {
                val folder = folderRepository.getById(initialFolderId)
                folderNameState.value = folder?.name
                own = folder?.scanMemory()
            }
            // Meme raison que pour la comparaison : le premier article ne doit pas
            // attendre la lecture du stock.
            if (isTracking) ensureStock()
            if (hasFormula) {
                val remembered = ScanMemoryResolver.formulaFor(mode, own, inherited)
                when {
                    remembered != null -> restore(remembered)
                    // Rien de retenu pour ce mode : la derniere formule enregistree
                    // utilisee, toutes listes confondues, comme avant la decision 40.
                    mode == ScanMode.OCR -> settings.lastRegexRuleId.first()
                        ?.let { id -> regexRuleRepository.getById(id) }
                        ?.let(::applyRule)
                }
            }
            // La cible se rouvrira dans ce mode.
            when {
                isCompare -> compareRepository.rememberMode(sessionId, mode)
                initialFolderId > 0 -> folderRepository.rememberMode(initialFolderId, mode)
            }
            // Une formule venue d'ailleurs — derniere enregistree, dossier d'origine
            // d'une comparaison — devient celle de la cible des cette ouverture : la
            // prochaine fois, elle ne dependra plus de ce qui s'est fait entre-temps.
            if (hasFormula) {
                val current = RememberedFormula(patternState.value, groupIndexState.value)
                if (ScanMemoryResolver.toRememberAtOpening(current, own?.formulas?.get(mode))) {
                    store(current)
                }
            }
            memoryReadyState.value = true
        }
        // Une seule file pour retenir la formule : les ecritures se suivent dans l'ordre,
        // et seule la derniere valeur compte quand la frappe va plus vite que la base.
        viewModelScope.launch {
            for (change in formulaChanges) writeFormula()
        }
    }

    /**
     * Remet en service la formule retenue. Si la bibliotheque la connait, elle y reste
     * cochee et les captures gardent la trace de la formule qui les a produites.
     */
    private suspend fun restore(formula: RememberedFormula) {
        val rule = regexRuleRepository.findByPattern(formula.pattern, formula.groupIndex)
        if (rule != null) {
            applyRule(rule)
        } else {
            setPattern(formula.pattern)
            setGroupIndex(formula.groupIndex)
        }
    }

    /** Signale que la formule a change : elle sera retenue pour le dossier ou la comparaison. */
    private fun rememberFormula() {
        if (memoryReadyState.value && hasFormula) formulaChanges.trySend(Unit)
    }

    private suspend fun writeFormula() {
        val pattern = patternState.value
        if (!ScanMemoryResolver.worthRemembering(pattern)) return
        store(RememberedFormula(pattern, groupIndexState.value))
    }

    /** Ecrit la formule de ce mode sur la comparaison ou sur le dossier. */
    private suspend fun store(formula: RememberedFormula) {
        val folder = folderIdState.value
        when {
            isCompare -> compareRepository.rememberFormula(sessionId, mode, formula)
            // Dans « Nouveau scan », le dossier n'existe qu'a la premiere capture : il
            // nait alors avec la formule du moment (ensureFolder).
            folder > 0 -> folderRepository.rememberFormula(folder, mode, formula)
        }
    }

    /**
     * La route qui rouvre ce meme scan dans un autre mode (decision 40) : meme dossier,
     * meme comparaison, meme sens du suivi, et le nom en cours d'une perception.
     */
    fun reopenRoute(newMode: ScanMode): String = Routes.scanAgain(
        mode = newMode,
        folderId = folderIdState.value,
        sessionId = sessionId,
        tracking = tracking,
        holder = holderState.value,
    )

    // ------------------------------------------------- Reception des analyses

    /**
     * Appele depuis le thread d'analyse CameraX.
     *
     * Consensus et filtrage anti-rafale sont faits ici, en synchrone, pour ne pas
     * lancer une coroutine par frame. L'ecriture en base, elle, part sur le scope du
     * ViewModel.
     *
     * Le consensus s'applique au scan de dossier et au suivi : en comparaison, le
     * chemin reste inchange (verrou anti-rebond seul), portee validee par l'utilisateur.
     */
    private fun onCodesDetected(codes: List<DetectedCode>) {
        if (isTracking && !trackingOpen) return
        if (isCompare) {
            val fresh = codes.filter { debouncer.accept(it.value) }
            if (fresh.isEmpty()) return
            viewModelScope.launch { compare(fresh.map { it.value }) }
            return
        }

        val conforming = codes.filter { RegexRuleEngine.conforms(it.value, compiledRegex) }
        val confirmed = consensus.submit(conforming.map { ConsensusCandidate(it.value, it.symbology) })
        consensusProgressState.value = consensus.peakProgress()
        val fresh = confirmed.filter { debouncer.accept(it.value) }
        if (fresh.isEmpty()) return
        if (isTracking) {
            launchTracking(fresh)
            return
        }

        viewModelScope.launch {
            val target = ensureFolder() ?: return@launch
            // Plusieurs codes dans la meme image : une ligne chacun.
            val results = scanRepository.recordAll(
                folderId = target,
                rawValues = fresh.map { it.value },
                mode = mode,
                symbologies = fresh.map { it.symbology },
                regexRuleId = activeRuleIdState.value,
            )
            publish(results)
        }
    }

    /**
     * Appele depuis le callback systeme `NfcAdapter.ReaderCallback` (thread de service
     * NFC, pas le thread principal).
     *
     * Un seul tag par detection, a la difference des codes optiques qui peuvent en
     * cumuler plusieurs dans une image : pas de liste de valeurs ici.
     */
    fun onNfcTagRead(tag: DetectedNfcTag) {
        if (isTracking && !trackingOpen) return
        if (!debouncer.accept(tag.value)) return
        if (isTracking) {
            launchTracking(listOf(ConsensusCandidate(tag.value, tag.symbology)))
            return
        }

        viewModelScope.launch {
            if (isCompare) {
                compare(listOf(tag.value))
                return@launch
            }
            val target = ensureFolder() ?: return@launch
            val results = scanRepository.recordAll(
                folderId = target,
                rawValues = listOf(tag.value),
                mode = mode,
                symbologies = listOf(tag.symbology),
            )
            publish(results)
        }
    }

    /**
     * Appele depuis le thread d'analyse CameraX, a chaque texte reconnu.
     *
     * Capture desarmee, rien n'est extrait : sans apercu en direct (decision 26), une
     * extraction a chaque image ne servirait plus a rien sur ce thread critique.
     *
     * Visible du module : un test y injecte un texte reconnu, faute de camera hors du
     * telephone.
     */
    internal fun onTextRecognized(rawText: String) {
        if (!capturingState.value) return
        if (isTracking && !trackingOpen) return
        val regex = compiledRegex ?: return
        val matches = RegexRuleEngine.extract(rawText, regex, groupIndexState.value)
        if (matches.isEmpty()) return

        if (isCompare) {
            val fresh = matches.filter { debouncer.accept(it) }
            if (fresh.isEmpty()) return
            viewModelScope.launch { compare(fresh) }
            return
        }

        val confirmed = consensus.submit(matches.map { ConsensusCandidate(it) })
        consensusProgressState.value = consensus.peakProgress()
        val fresh = confirmed.filter { debouncer.accept(it.value) }
        if (fresh.isEmpty()) return
        if (isTracking) {
            launchTracking(fresh)
            return
        }

        viewModelScope.launch {
            val target = ensureFolder() ?: return@launch
            // Chaque correspondance de la formule produit sa propre ligne.
            val results = scanRepository.recordAll(
                folderId = target,
                rawValues = fresh.map { it.value },
                mode = mode,
                regexRuleId = activeRuleIdState.value,
            )
            publish(results)
        }
    }

    /**
     * Confronte les valeurs lues a la liste de reference.
     *
     * Le verdict est rendu en memoire, l'ecriture suit. Plusieurs codes dans la meme
     * image donnent plusieurs verdicts : la regle "une ligne par code" vaut aussi ici.
     */
    private suspend fun compare(values: List<String>) {
        val current = ensureEngine() ?: return
        val outcomes = compareMutex.withLock { values.map(current::submit) }
        outcomes.forEach { outcome ->
            compareRepository.persistOutcome(sessionId, outcome)
        }
        publishCompare(outcomes)
    }

    /**
     * Renvoie le moteur, en le chargeant au premier appel.
     * Le mutex evite qu'une rafale de frames en construise deux.
     */
    private suspend fun ensureEngine(): CompareEngine? = compareMutex.withLock {
        engine ?: compareRepository.loadEngine(sessionId)?.also { engine = it }
    }

    /**
     * Signature de retour d'une lecture en comparaison.
     *
     * Trois issues possibles, par ordre de priorite dans une meme image : une entree
     * validee prime sur tout le reste, c'est la confirmation attendue ; une entree
     * deja validee vient ensuite ; une valeur hors liste ferme la marche.
     *
     * Seule l'entree validee se signale a la main et a l'oreille. Une entree deja
     * validee ou une valeur hors liste ne fait ni son ni vibration (decisions 33 puis
     * 39) : rien n'est ecrit et aucun compteur ne bouge.
     */
    private fun publishCompare(outcomes: List<CompareOutcome>) {
        val matched = outcomes.filterIsInstance<CompareOutcome.Matched>()
        val already = outcomes.filterIsInstance<CompareOutcome.AlreadyMatched>()
        val outOfList = outcomes.filterIsInstance<CompareOutcome.OutOfList>()

        when {
            matched.isNotEmpty() -> {
                feedback.success()
                lastEventState.value = ScanEvent.Matched(
                    if (matched.size == 1) matched.first().referenceValue else "${matched.size} codes",
                )
            }

            already.isNotEmpty() -> {
                lastEventState.value = ScanEvent.AlreadyMatched(already.first().referenceValue)
            }

            outOfList.isNotEmpty() -> {
                lastEventState.value = ScanEvent.OutOfList(outOfList.first().value)
            }

            // Que des valeurs illisibles : ne rien faire.
            else -> Unit
        }
    }

    // ------------------------------------------------------------------ Suivi

    /**
     * Fait d'une lecture un mouvement. Appele depuis la source de capture, comme les
     * deux autres destinations : le nom en cours et l'heure sont pris ici, au moment de
     * la lecture (« la date est automatique au moment du scan »), puis l'ecriture part
     * sur le scope du ViewModel.
     */
    private fun launchTracking(reads: List<ConsensusCandidate>) {
        val kind = tracking ?: return
        val name = holderState.value
        val at = System.currentTimeMillis()
        viewModelScope.launch { track(kind, reads, name, at) }
    }

    /**
     * Le verdict est rendu en memoire, l'ecriture suit. Plusieurs articles dans la meme
     * image donnent plusieurs mouvements : « une ligne par code » vaut aussi ici.
     */
    private suspend fun track(
        kind: MovementKind,
        reads: List<ConsensusCandidate>,
        name: String?,
        at: Long,
    ) {
        val current = ensureStock() ?: return
        val outcomes = stockMutex.withLock {
            reads.map { read ->
                when (kind) {
                    MovementKind.PERCEPTION -> current.perceive(read.value, name)
                    MovementKind.REINTEGRATION -> current.reintegrate(read.value)
                }
            }
        }
        outcomes.forEach { outcome ->
            trackingRepository.persist(initialFolderId, outcome, at = at)
        }
        if (publishTracking(outcomes, at)) return

        // Aucun mouvement dans cette image. En perception, un numero absent du dossier
        // peut y entrer, mais seulement si l'utilisateur le confirme (decision 38) : une
        // lecture de travers ne doit pas creer un article toute seule. Un seul a la fois.
        if (kind != MovementKind.PERCEPTION || name == null) return
        val index = outcomes.indexOfFirst { it is StockOutcome.Unknown }
        if (index < 0) return
        val unknown = outcomes[index] as StockOutcome.Unknown
        pendingAdditionState.value = PendingAddition(
            value = unknown.value,
            symbology = reads[index].symbology,
            name = name,
            at = at,
        )
        refreshTrackingGate()
    }

    /**
     * Renvoie l'etat du stock, en le chargeant au premier appel.
     * Le mutex evite qu'une rafale de frames en construise deux.
     */
    private suspend fun ensureStock(): StockEngine? = stockMutex.withLock {
        if (initialFolderId <= 0) return@withLock null
        stock ?: trackingRepository.loadEngine(initialFolderId).also { stock = it }
    }

    /**
     * Signature de retour d'une lecture du suivi. Un seul signal par image, comme
     * ailleurs : un mouvement pose s'entend et se lit, c'est la confirmation attendue.
     */
    private fun publishTracking(outcomes: List<StockOutcome>, at: Long): Boolean {
        val perceived = outcomes.filterIsInstance<StockOutcome.Perceived>()
        val reintegrated = outcomes.filterIsInstance<StockOutcome.Reintegrated>()

        return when {
            perceived.isNotEmpty() -> {
                feedback.success()
                remember(perceived.map { it.value to it.name }, at)
                lastEventState.value = ScanEvent.Perceived(perceived.first().value, perceived.size)
                true
            }

            reintegrated.isNotEmpty() -> {
                feedback.success()
                remember(reintegrated.map { it.value to it.name }, at)
                lastEventState.value =
                    ScanEvent.Reintegrated(reintegrated.first().value, reintegrated.size)
                true
            }

            // Une lecture refusee — article deja percu, deja en stock — ne fait rien :
            // ni son, ni vibration, ni bandeau. Regle de l'utilisateur (« un refus ne
            // fait rien », decision 38). Ne pas y remettre de signal sans demande.
            else -> false
        }
    }

    /** Ajoute au tiroir les mouvements qui viennent d'etre poses, le dernier en tete. */
    private fun remember(moved: List<Pair<String, String>>, at: Long) {
        trackedState.update { known ->
            val added = moved.mapIndexed { index, (value, name) ->
                TrackedMovement(order = known.size + index, value = value, name = name, at = at)
            }
            added.reversed() + known
        }
    }

    /**
     * Donne le nom de la personne qui percoit, et ouvre la lecture. Un nom vide n'est
     * pas un nom : la fenetre reste la.
     */
    fun setHolder(rawName: String) {
        val name = AssignedName.normalize(rawName) ?: return
        holderState.value = name
        askingHolderState.value = false
        // Un article encore dans le champ ne doit pas partir au nouveau nom sur la lancee
        // d'une lecture commencee pour le precedent.
        debouncer.reset()
        consensus.reset()
        consensusProgressState.value = 0f
        refreshTrackingGate()
    }

    /** « Changer » : passe a la personne suivante. Rien ne se lit tant que la fenetre est la. */
    fun askHolder() {
        if (tracking != MovementKind.PERCEPTION) return
        askingHolderState.value = true
        refreshTrackingGate()
    }

    /**
     * Ferme la fenetre du nom sans en changer. Renvoie faux s'il n'y a toujours pas de
     * nom : sans lui, une perception n'a pas lieu, et l'ecran n'a plus qu'a se fermer.
     */
    fun dismissHolder(): Boolean {
        askingHolderState.value = false
        refreshTrackingGate()
        return holderState.value != null
    }

    /**
     * « Ajouter » : le numero entre dans le dossier par le meme chemin qu'une capture
     * de « Reprendre le scan » — meme mise en forme, meme regle de doublon —, puis part
     * au nom de la personne en cours au moment de la lecture.
     */
    fun confirmAddition() {
        val pending = pendingAdditionState.value ?: return
        pendingAdditionState.value = null
        viewModelScope.launch {
            val result = scanRepository.record(
                folderId = initialFolderId,
                rawValue = pending.value,
                mode = mode,
                symbology = pending.symbology,
                regexRuleId = activeRuleIdState.value,
                scannedAt = pending.at,
            )
            when (result) {
                is ScanRecordResult.Saved -> stockMutex.withLock {
                    stock?.add(StockArticle(result.id, result.value, null))
                }
                // Entre dans le dossier entre-temps, par une autre voie : on repart de
                // ce que dit la base plutot que de deviner.
                is ScanRecordResult.Duplicate -> stockMutex.withLock { stock = null }
                ScanRecordResult.Ignored -> Unit
            }
            track(
                kind = MovementKind.PERCEPTION,
                reads = listOf(ConsensusCandidate(pending.value, pending.symbology)),
                name = pending.name,
                at = pending.at,
            )
            refreshTrackingGate()
        }
    }

    /** « Annuler » : rien n'est ecrit, la lecture reprend. */
    fun dismissAddition() {
        val pending = pendingAdditionState.value ?: return
        pendingAdditionState.value = null
        // Le numero est sans doute encore dans le champ : son verrou anti-rebond repart,
        // pour que la fenetre ne se rouvre pas a l'instant ou elle se ferme.
        debouncer.accept(pending.value)
        consensus.reset()
        consensusProgressState.value = 0f
        refreshTrackingGate()
    }

    private fun refreshTrackingGate() {
        // Une fenetre ouverte, quelle qu'elle soit, suspend la lecture.
        val blocked = askingHolderState.value || pendingAdditionState.value != null
        trackingOpen = when (tracking) {
            MovementKind.PERCEPTION -> holderState.value != null && !blocked
            MovementKind.REINTEGRATION -> true
            null -> false
        }
    }

    private fun publish(results: List<ScanRecordResult>) {
        // Un seul signal par image, meme si elle contenait plusieurs codes : enchainer
        // cinq bips serait illisible a l'oreille. Seul l'enregistrement se signale :
        // un doublon ne fait ni son ni vibration (decisions 33 puis 39).
        val saved = results.filterIsInstance<ScanRecordResult.Saved>()
        val duplicates = results.filterIsInstance<ScanRecordResult.Duplicate>()

        when {
            saved.isNotEmpty() -> {
                feedback.success()
                lastEventState.value = ScanEvent.Saved(
                    if (saved.size == 1) saved.first().value else "${saved.size} codes",
                )
            }

            duplicates.isNotEmpty() -> {
                lastEventState.value = ScanEvent.Duplicate(duplicates.first().value)
            }

            // Que des valeurs vides : ne rien faire, conformement a la regle d'erreur.
            else -> Unit
        }
    }

    /**
     * Renvoie le dossier a alimenter, en le creant au premier code si necessaire.
     * Le mutex garantit qu'une rafale de frames ne cree pas deux dossiers.
     */
    private suspend fun ensureFolder(): Long? = folderMutex.withLock {
        val current = folderIdState.value
        if (current > 0) return@withLock current

        val pattern = patternState.value
        val created = folderRepository.create(
            name = folderRepository.defaultName(mode),
            defaultScanMode = mode,
            // Le dossier nait avec la formule qui a produit sa premiere capture.
            formula = RememberedFormula(pattern, groupIndexState.value)
                .takeIf { hasFormula && pattern.isNotEmpty() && ScanMemoryResolver.worthRemembering(pattern) },
        )
        folderIdState.value = created
        folderNameState.value = folderRepository.getById(created)?.name
        created
    }

    // ------------------------------------------------------ Edition de formule

    /** Saisie a la volee : la formule est recompilee et validee a chaque frappe. */
    fun setPattern(value: String) {
        patternState.value = value
        validationState.value = RegexRuleEngine.validate(value)
        compiledRegex = RegexRuleEngine.compileOrNull(value)
        groupCountState.value = RegexRuleEngine.capturingGroupCount(value)
        if (groupIndexState.value > groupCountState.value) groupIndexState.value = 0
        // Une formule modifiee n'est plus celle de la bibliotheque.
        activeRuleIdState.value = null
        // Desarmer : on ne veut pas enregistrer avec une formule en cours de frappe.
        if (mode == ScanMode.OCR) capturingState.value = false
        rememberFormula()
    }

    fun setGroupIndex(index: Int) {
        groupIndexState.value = index
        rememberFormula()
    }

    fun applyRule(rule: RegexRuleEntity) {
        patternState.value = rule.pattern
        validationState.value = RegexRuleEngine.validate(rule.pattern)
        compiledRegex = RegexRuleEngine.compileOrNull(rule.pattern)
        groupCountState.value = RegexRuleEngine.capturingGroupCount(rule.pattern)
        groupIndexState.value = rule.groupIndex
        activeRuleIdState.value = rule.id
        capturingState.value = false
        rememberFormula()
        viewModelScope.launch {
            regexRuleRepository.markUsed(rule.id)
            settings.setLastRegexRuleId(rule.id)
        }
    }

    fun saveCurrentRule(name: String) = viewModelScope.launch {
        when (val result = regexRuleRepository.save(name, patternState.value, groupIndexState.value)) {
            is RegexSaveResult.Saved -> {
                activeRuleIdState.value = result.id
                settings.setLastRegexRuleId(result.id)
                lastEventState.value = ScanEvent.Notice(R.string.ocr_saved_notice)
            }

            is RegexSaveResult.Invalid ->
                lastEventState.value = ScanEvent.Error(result.message)

            RegexSaveResult.NameTaken ->
                lastEventState.value = ScanEvent.Notice(R.string.ocr_name_taken)
        }
    }

    fun deleteRule(rule: RegexRuleEntity) = viewModelScope.launch {
        regexRuleRepository.delete(rule)
        if (activeRuleIdState.value == rule.id) activeRuleIdState.value = null
    }

    /**
     * Arme ou desarme la capture. Impossible d'armer sur une formule invalide : le
     * scan tournerait sans jamais rien retenir.
     */
    fun toggleCapture() {
        if (mode != ScanMode.OCR) return
        if (validationState.value !is RegexRuleEngine.Validation.Valid) {
            lastEventState.value = ScanEvent.Notice(R.string.ocr_need_valid)
            return
        }
        debouncer.reset()
        consensus.reset()
        consensusProgressState.value = 0f
        capturingState.value = !capturingState.value
    }

    // ----------------------------------------------------------------- Divers

    fun toggleTorch() {
        torchState.value = !torchState.value
    }

    fun deleteItem(item: ScanItemEntity) = viewModelScope.launch {
        scanRepository.delete(item)
        // Le code redevient scannable immediatement apres une suppression volontaire.
        debouncer.reset()
        consensus.reset()
        consensusProgressState.value = 0f
    }

    fun onCameraError(message: String) {
        lastEventState.value = ScanEvent.Error(message)
    }

    fun consumeEvent() {
        lastEventState.value = null
    }

    override fun onCleared() {
        // Jamais demande, jamais cree : il n'y a alors rien a fermer.
        if (analyzerHolder.isInitialized()) {
            when (val current = analyzer) {
                is BarcodeAnalyzer -> current.close()
                is OcrAnalyzer -> current.close()
            }
        }
        feedback.release()
        super.onCleared()
    }

    private companion object {
        /** ~100 ms de tenue camera a la cadence capteur : les erreurs transitoires n'y survivent pas. */
        const val CONSENSUS_THRESHOLD_CODE = 3

        /** Plus haut qu'en optique pure : le bruit par frame de l'OCR est plus eleve. */
        const val CONSENSUS_THRESHOLD_OCR = 5
    }
}
