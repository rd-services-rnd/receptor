package main

import (
	"bufio"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"io"
	"net"
	"os"
	"path/filepath"
)

type brokerSession struct {
	conn    net.Conn
	stdin   io.Reader
	stdout  *bufio.Writer
	stderr  io.Writer
	cwd     string
	home    string
	file    *os.File
	newFile *incomingFile
	photo   *stagedPhoto
}

func newBrokerSession(conn net.Conn, stdin io.Reader, stdout, stderr io.Writer, cwd, home string) *brokerSession {
	return &brokerSession{conn: conn, stdin: stdin, stdout: bufio.NewWriter(stdout), stderr: stderr, cwd: cwd, home: home}
}

func (s *brokerSession) run() int {
	defer s.stdout.Flush()
	defer s.discardUnfinishedNewFile()
	defer s.discardPhoto()
	replies := bufio.NewReaderSize(s.conn, 64*1024)
	for {
		line, readErr := replies.ReadBytes('\n')
		if len(line) > 0 {
			reply, err := parseBrokerReply(line)
			if err != nil {
				fmt.Fprintf(s.stderr, "receptor: bad reply from broker: %v\n", err)
				return exitSoftware
			}
			if code, finished := s.handleReply(reply); finished {
				return code
			}
		}
		if readErr != nil {
			s.stdout.Flush()
			fmt.Fprintln(s.stderr, "receptor: the broker closed the connection early")
			return exitUnavail
		}
	}
}

func (s *brokerSession) handleReply(reply brokerReply) (code int, finished bool) {
	switch reply.kind {
	case replyOutput:
		s.stdout.WriteString(reply.text)
	case replyError:
		s.stdout.Flush()
		io.WriteString(s.stderr, reply.text)
	case replyExit, replyMissingExit:
		return s.finish(reply), true
	case replyStdin:
		go sendStdin(s.conn, s.stdin)
	case replyPhotoStage:
		code = s.stagePhoto(reply.path)
	case replyPhotoCommit:
		code = s.commitPhoto()
	case replyPhotoDiscard:
		s.discardPhoto()
	case replyFileNew:
		code = s.createNewFile(reply.path)
	case replyFileOpen:
		code = s.openFile(reply.path)
	case replyFileData:
		code = s.writeFileData(reply.encoded)
	case replyFileClose:
		code = s.closeFile()
	case replyPathKind:
		code = s.sendPathKind(reply.path)
	}
	return code, code != exitOK
}

func (s *brokerSession) finish(reply brokerReply) int {
	s.stdout.Flush()
	isFileCutOff := s.file != nil
	if isFileCutOff {
		s.file.Close()
	}
	if reply.kind == replyMissingExit {
		return exitSoftware
	}
	if isFileCutOff && reply.code == exitOK {
		fmt.Fprintln(s.stderr, "receptor: the file was cut off before it finished")
		return exitSoftware
	}
	return reply.code
}

func (s *brokerSession) createNewFile(path string) int {
	if s.file != nil {
		return exitSoftware
	}
	newFile, err := createIncomingFile(s.home, path)
	if err != nil {
		fmt.Fprintln(s.stderr, "receptor: couldn't create the file in this folder")
		return exitDenied
	}
	s.newFile = newFile
	s.file = newFile.file
	return exitOK
}

func (s *brokerSession) openFile(requested string) int {
	if s.newFile != nil {
		return exitSoftware
	}
	if s.file != nil {
		s.file.Close()
	}
	path, inside := findInsideFileRoots(resolve(requested, s.cwd), s.cwd)
	if !inside {
		s.stdout.Flush()
		fmt.Fprintln(s.stderr, outsideFileRoots(requested))
		return exitDenied
	}
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		return s.failOnFile(err)
	}
	file, err := os.OpenFile(path, os.O_CREATE|os.O_TRUNC|os.O_WRONLY, 0o600)
	if err != nil {
		return s.failOnFile(err)
	}
	s.file = file
	return exitOK
}

func (s *brokerSession) writeFileData(encoded encodedFileData) int {
	if s.file == nil {
		return exitSoftware
	}
	data, err := parseFileData(encoded)
	if err != nil {
		return exitSoftware
	}
	if _, err := s.file.Write(data.bytes); err != nil {
		return s.failOnFile(err)
	}
	return exitOK
}

func (s *brokerSession) closeFile() int {
	if s.file == nil {
		return exitOK
	}
	err := s.file.Close()
	if s.newFile != nil {
		if err != nil {
			return exitSoftware
		}
		s.newFile.root.Close()
		s.newFile = nil
	}
	if err != nil {
		return s.failOnFile(err)
	}
	s.file = nil
	if s.photo != nil {
		return s.confirmPhoto(framePhotoReady)
	}
	return exitOK
}

func (s *brokerSession) failOnFile(err error) int {
	fmt.Fprintf(s.stderr, "receptor: %v\n", err)
	return exitSoftware
}

func (s *brokerSession) discardUnfinishedNewFile() {
	if s.newFile != nil {
		s.newFile.discard(s.stderr)
	}
}

func (s *brokerSession) sendPathKind(path string) int {
	if filepath.IsAbs(path) {
		path, _ = findInsideFileRoots(path, s.cwd)
	}
	if json.NewEncoder(s.conn).Encode(frame{T: framePathKind, D: readPathKind(path)}) != nil {
		return exitUnavail
	}
	return exitOK
}

func sendStdin(conn net.Conn, stdin io.Reader) {
	enc := json.NewEncoder(conn)
	buf := make([]byte, 32*1024)
	for {
		n, err := stdin.Read(buf)
		if n > 0 {
			if enc.Encode(frame{T: frameStdinData, D: base64.StdEncoding.EncodeToString(buf[:n])}) != nil {
				return
			}
		}
		if err != nil {
			enc.Encode(frame{T: frameStdinEnd})
			return
		}
	}
}
