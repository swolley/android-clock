package it.sveglialuoghi.proposal

import it.sveglialuoghi.domain.Proposal

/** Shows a proposal to the user. The real notification arrives in Task 9. */
interface ProposalNotifier {
    fun show(p: Proposal)
}

/** Placeholder until the proposal notification exists: shows nothing. */
object NoOpProposalNotifier : ProposalNotifier {
    override fun show(p: Proposal) = Unit
}
