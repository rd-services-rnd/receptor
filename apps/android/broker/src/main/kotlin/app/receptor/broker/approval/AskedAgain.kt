package app.receptor.broker.approval

import receptor.core.approval.ApprovalPool

internal fun Approvals.Request.isAskedAgainBy(next: Approvals.Request): Boolean =
    kind == Approvals.Kind.SIGN_IN && next.kind == Approvals.Kind.SIGN_IN && id != next.id &&
        clientName == next.clientName && via == next.via && (addition == null) == (next.addition == null)

internal fun openInPlaceOfEarlier(pool: ApprovalPool<Approvals.Request, Approvals.Reply, Approvals.Ended>, request: Approvals.Request) {
    pool.addOpen(request.id, request, request.createdAt, request.answer)
    pool.endWhere({ it.isAskedAgainBy(request) }, Approvals.Reply(false), isByOwner = false)
}
