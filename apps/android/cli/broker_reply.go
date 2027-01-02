package main

import (
	"encoding/base64"
	"encoding/json"
)

type replyKind uint8

const (
	replyIgnored replyKind = iota
	replyOutput
	replyError
	replyExit
	replyMissingExit
	replyStdin
	replyFileOpen
	replyFileData
	replyFileClose
	replyPathKind
	replyFileNew
	replyPhotoStage
	replyPhotoCommit
	replyPhotoDiscard
)

type brokerReply struct {
	kind    replyKind
	text    string
	code    int
	path    string
	encoded encodedFileData
}

func parseBrokerReply(line []byte) (brokerReply, error) {
	var f frame
	if err := json.Unmarshal(line, &f); err != nil {
		return brokerReply{}, err
	}
	switch f.T {
	case frameOut:
		return brokerReply{kind: replyOutput, text: f.D}, nil
	case frameErr:
		return brokerReply{kind: replyError, text: f.D}, nil
	case frameExit:
		if f.C == nil {
			return brokerReply{kind: replyMissingExit}, nil
		}
		return brokerReply{kind: replyExit, code: *f.C}, nil
	case frameAskStdin:
		return brokerReply{kind: replyStdin}, nil
	case framePhotoStage:
		return brokerReply{kind: replyPhotoStage, path: f.Path}, nil
	case framePhotoCommit:
		return brokerReply{kind: replyPhotoCommit}, nil
	case framePhotoDiscard:
		return brokerReply{kind: replyPhotoDiscard}, nil
	case frameFileNew:
		return brokerReply{kind: replyFileNew, path: f.Path}, nil
	case frameFileOpen:
		return brokerReply{kind: replyFileOpen, path: f.Path}, nil
	case frameFileData:
		return brokerReply{kind: replyFileData, encoded: encodedFileData(f.D)}, nil
	case frameFileClose:
		return brokerReply{kind: replyFileClose}, nil
	case frameAskPathKind:
		return brokerReply{kind: replyPathKind, path: f.Path}, nil
	default:
		return brokerReply{kind: replyIgnored}, nil
	}
}

type encodedFileData string

type fileData struct {
	bytes []byte
}

func parseFileData(encoded encodedFileData) (fileData, error) {
	data, err := base64.StdEncoding.DecodeString(string(encoded))
	if err != nil {
		return fileData{}, err
	}
	return fileData{bytes: data}, nil
}
