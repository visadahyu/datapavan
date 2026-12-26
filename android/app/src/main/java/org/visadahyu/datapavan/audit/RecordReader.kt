package org.visadahyu.datapavan.audit

import android.content.Context
import android.net.Uri
import android.os.RemoteException
import java.io.File
import java.io.IOException
import java.time.LocalDate
import org.visadahyu.datapavan.core.NativePacks
import org.visadahyu.datapavan.datapack.DataPackRules
import org.visadahyu.datapavan.datapack.DataPackStore
import org.visadahyu.datapavan.datapack.RecordPolicies
import org.visadahyu.datapavan.safety.Stores

/** What the page "Is this copy genuine?" shows of the public record: this copy, the other editions, the pack in use. */
internal class RecordReading(
    val own: RecordState,
    val ownEdition: RecordEdition,
    /** The other editions that this one looks at, by the name to show. */
    val others: List<Pair<RecordEdition, RecordState>>,
    /**
     * The imported pack in use: its number, and where its proof stands ([RecordState.Confirmed], [RecordState.NoAnswer], or
     * null for none). Null without a pack.
     */
    val pack: Pair<Int, RecordState?>?,
)

/**
 * Reads where the files on this phone stand in the public record of releases (ADR 0062, decision 5). The files are hashed
 * here; every proof is read in a reader's process of its own, isolated, started for this and ended with it: the parsers'
 * own process has read other apps' files, this edition's sibling among them, and one that a crafted copy subverted could
 * answer for itself. The answer's numbers are checked here ([ProofAnswer.decode]), and the pinned keys have their say here.
 * Nothing is sent, and no verdict is kept. Blocks: never on the main thread.
 */
internal class RecordReader(context: Context) {
    private val context = context.applicationContext
    private val packs = DataPackStore.get(this.context, NativePacks)
    private val proofs = ProofStore(File(this.context.noBackupFilesDir, Stores.DATAPACK.name))
    private val keys = SubmitKeys.ALL
    private val policies get() = RecordPolicies.held(packs.bundled, packs.active.takeIf { packs.isImported })

    private class Phone(val own: InstalledCopy, val others: List<Pair<RecordEdition, InstalledCopy?>>, val pack: List<AskedFile>, val number: Int) {
        val copies get() = others.mapNotNull { it.second } + own
    }

    fun read(): RecordReading {
        val phone = phone()
        val asked = asked(phone)
        return Parsers(context, PROCESS).use { reader ->
            val checks = List(asked.size) { mutableListOf<ProofCheck>() }
            var isWhole = true
            for (kept in proofs.all()) {
                val found = when (val said = answer(reader, kept.text, asked)) {
                    is ProofAnswer.One -> listOfNotNull(said.file?.let { it to said.check })
                    is ProofAnswer.Listed -> said.checks.mapIndexed { index, check -> index to check }
                    null -> {
                        isWhole = false
                        continue
                    }
                }
                val seen = found.map { (index, check) -> index to held(check, asked[index].sha256, keys) }.filter { it.second is ProofCheck.Seen }
                seen.forEach { (index, check) -> checks[index] += check }
                if (isOutlived(seen.isNotEmpty(), phone.copies)) proofs.drop(kept)
            }
            val answered = packs.file(LIST)?.let { text -> answer(reader, text, asked).also { if (it == null) isWhole = false } }
            val list = answered as? ProofAnswer.Listed
            fun state(copy: InstalledCopy?): RecordState {
                val index = copy?.file?.let { file -> asked.indexOfFirst { it.sha256 == file.sha256 && it.listed == listed(copy) } } ?: -1
                val onList = list?.checks?.getOrNull(index)?.let { held(it, asked[index].sha256, keys) }
                return recordState(copy, checks.getOrNull(index).orEmpty(), onList, copy?.let { list?.releases?.get(it.edition) }, isWhole)
            }
            RecordReading(
                state(phone.own),
                phone.own.edition,
                phone.others.map { (edition, copy) -> edition to state(copy) },
                phone.pack.takeIf { it.isNotEmpty() }?.let { files -> phone.number to (confirmed(files.flatMap { checks[asked.indexOf(it)] }) ?: RecordState.NoAnswer.takeUnless { isWhole }) },
            )
        }
    }

    /** Reads the proof or the list of proofs the user picked and keeps it where it holds for a file here; else why not. */
    fun import(uri: Uri): ProofRefusal? {
        val text = try {
            context.contentResolver.openInputStream(uri)?.use { DataPackStore.readAtMost(it, ProofStore.MAX_BYTES) }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } ?: return ProofRefusal.UNREADABLE
        if (text.size > ProofStore.MAX_BYTES) return ProofRefusal.DAMAGED
        val asked = asked(phone())
        val refusal = Parsers(context, PROCESS).use { importRefusal(answer(it, text, asked), asked, keys) }
        return refusal ?: ProofRefusal.UNREADABLE.takeUnless { proofs.keep(text) }
    }

    private fun answer(reader: Parsers, text: ByteArray, asked: List<AskedFile>): ProofAnswer? {
        val held = policies
        val numbers = try {
            reader.checkProofs(text, RecordQuestion(asked, keys, held))
        } catch (_: RemoteException) {
            null
        }
        return ProofAnswer.decode(numbers, asked.size, keys.size, held.size)
    }

    private fun asked(phone: Phone): List<AskedFile> =
        (phone.copies.mapNotNull { copy -> copy.file?.let { AskedFile(it.sha256, listed(copy)) } } + phone.pack).distinct()

    /** The name a copy's version has on a list; one that is no version of the project's has none, and is never repeated. */
    private fun listed(copy: InstalledCopy): String =
        if (copy.play) "-" else ReleaseVersion.parse(copy.file?.version)?.let { copy.edition.listed(it.toString()) } ?: "-"

    private fun phone(): Phone {
        val own = context.packageName
        val signers = AppSigners.parse(packs.text(AppSigners.APPS_PATH).orEmpty(), packs.text(AppSigners.SIGNERS_PATH).orEmpty())
        val fresh = !DataPackRules.isStale(packs.active.date, LocalDate.now())
        fun copy(packageName: String) = installedCopy(packageName, InstalledFile.read(context, packageName), signers, fresh)
        fun other(packageName: String) = if (InstalledFile.packageInfo(context, packageName) == null) null else copy(packageName)
        val advanced = own.startsWith(RecordEdition.ADVANCED.packageName)
        val others = if (advanced) listOf(RecordEdition.BASIC.packageName, PLAY).mapNotNull(::other).map { it.edition to it }.ifEmpty { listOf(RecordEdition.BASIC to null) }
        else listOf(RecordEdition.ADVANCED to other(RecordEdition.ADVANCED.packageName))
        val self = copy(own).copy(edition = if (advanced) RecordEdition.ADVANCED else RecordEdition.BASIC)
        val pack = packs.importedBytes()
        return Phone(self, others, pack?.let { packFiles(it, packs.active.sequence) }.orEmpty(), packs.active.sequence)
    }

    companion object {
        /** Datapavan Basic for Google Play. */
        const val PLAY = "org.visadahyu.datapavan.lite"
        const val LIST = "transparency/proofs.txt"

        /** The name of the reader's own isolated process, beside the parsers'. */
        private const val PROCESS = "proofs"

        /** The app [packageName] with its main [file] as just read, and who signed it by the list of official keys in use. */
        fun installedCopy(packageName: String, file: InstalledFile.Read?, signers: AppSigners, fresh: Boolean): InstalledCopy {
            val edition = RecordEdition.entries.firstOrNull { it.packageName == packageName } ?: RecordEdition.BASIC
            val signer = signerOf(signers.judge(packageName, file?.signing, fresh), file?.signing?.debug == true)
            return InstalledCopy(edition, signer, packageName == PLAY, file)
        }

        /**
         * By the verdict on the app's signature (ADR 0018). A key of the project's that leaked is the project's here: a copy
         * signed with it is just what the record can tell from the published one.
         */
        fun signerOf(verdict: SignatureVerdict?, debug: Boolean): RecordSigner = when {
            debug -> RecordSigner.TEST
            verdict is SignatureVerdict.Genuine || verdict is SignatureVerdict.Compromised -> RecordSigner.PROJECT
            verdict == null -> RecordSigner.UNREAD
            else -> RecordSigner.OTHER
        }

        /**
         * The imported pack as it is stored, and as `signify` wrote it: its first line is a comment that nobody signs, so
         * that a changed one changes the file's hash and nothing in the pack.
         */
        fun packFiles(pack: ByteArray, sequence: Int): List<AskedFile> {
            val end = pack.indexOf('\n'.code.toByte())
            val written = COMMENT.toByteArray() + pack.copyOfRange(end, pack.size)
            return listOf(pack, written).map { AskedFile(InstalledFile.sha256(it.inputStream()), "datapavan-data-$sequence.pack") }.distinct()
        }

        /** What `signify -S -e -s datapavan-data-1.sec` writes. */
        private const val COMMENT = "untrusted comment: verify with datapavan-data-1.pub"
    }
}
