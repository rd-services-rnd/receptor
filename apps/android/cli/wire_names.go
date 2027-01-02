package main

const (
	wireVersion           = 1
	wireCommand           = "cmd"
	frameOut              = "out"
	frameErr              = "err"
	frameExit             = "exit"
	frameAskStdin         = "stdin"
	frameStdinData        = "in"
	frameStdinEnd         = "eof"
	framePhotoStage       = "photo-stage"
	framePhotoReady       = "photo-ready"
	framePhotoCommit      = "photo-commit"
	framePhotoSaved       = "photo-saved"
	framePhotoDiscard     = "photo-discard"
	frameFileNew          = "fnew"
	frameFileOpen         = "fopen"
	frameFileData         = "fdata"
	frameFileClose        = "fclose"
	frameAskPathKind      = "pathkind"
	framePathKind         = "kind"
	wireSharedStorage     = "/storage"
	wireSharedStorageLink = "/sdcard"
	wirePathKindFile      = "file"
	wirePathKindFolder    = "folder"
	wirePathKindMissing   = "missing"
	wirePathKindOther     = "other"
)
