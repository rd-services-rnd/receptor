import type {
  ApiPath, ClearPhoneRequest, CutOffReply, DisconnectAgentsReply, DisconnectAgentsRequest, DisconnectConnectionRequest, DoneReply, LinkPhoneReply, LinkPhoneRequest, PauseReply, PauseRequest, PhoneRequest,
  RemoveAgentPhoneRequest, RenameAgentPhoneReply, RenameAgentPhoneRequest, SignOutAgentSignInRequest, UpdatePhoneReply, UpdatePhoneRequest,
} from "../../../src/api/owner-api.ts";

export interface OwnerCommands {
  [ApiPath.Pause]: { request: PauseRequest; reply: PauseReply };
  [ApiPath.DisconnectAgents]: { request: DisconnectAgentsRequest; reply: DisconnectAgentsReply };
  [ApiPath.SignOutAgentSignIn]: { request: SignOutAgentSignInRequest; reply: CutOffReply };
  [ApiPath.RemoveAgentPhone]: { request: RemoveAgentPhoneRequest; reply: CutOffReply };
  [ApiPath.RenameAgentPhone]: { request: RenameAgentPhoneRequest; reply: RenameAgentPhoneReply };
  [ApiPath.DisconnectConnection]: { request: DisconnectConnectionRequest; reply: CutOffReply };
  [ApiPath.DisconnectPhone]: { request: PhoneRequest; reply: CutOffReply };
  [ApiPath.ClearPhone]: { request: ClearPhoneRequest; reply: DoneReply };
  [ApiPath.UpdatePhone]: { request: UpdatePhoneRequest; reply: UpdatePhoneReply };
  [ApiPath.UnlinkPhone]: { request: PhoneRequest; reply: DoneReply };
  [ApiPath.LinkPhone]: { request: LinkPhoneRequest; reply: LinkPhoneReply };
}
