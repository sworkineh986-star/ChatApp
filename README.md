# Real-Time Chat Application (Java Sockets)

Client-server chat over TCP/IP for a local network. Java 8 or newer, no external libraries.

## Run
Compile (from this folder):

    javac -encoding UTF-8 -d out src/*.java

Start the server (one computer):

    java -cp out ChatServer            (port 5000; or: java -cp out ChatServer 6000)

Start a client (once per user, each in a new terminal):

    java -cp out ChatClient

On Windows you can instead double-click `run-server.bat`, then `run-client.bat` once per user.

**Over a LAN:** enter the server computer's IP address in the client (the server prints it
at start-up; on Windows `ipconfig` also shows it). Both computers must be on the same
network, and the server's firewall must allow Java / TCP port 5000.

## Files
| File | Role |
|---|---|
| `src/ChatServer.java` | Opens the `ServerSocket`, accepts clients, keeps the user list, broadcasts |
| `src/ClientHandler.java` | Serves one client on its own thread, detects disconnections |
| `src/ChatClient.java` | Swing window that connects with `Socket` |

## Requirements
| Requirement | Where it is met |
|---|---|
| 1. Server using ServerSocket | `ChatServer.start()` |
| 2. Client using Socket | `ChatClient.connect()` |
| 3. Multiple simultaneous users (min. 5) | Accept loop in `ChatServer.start()`; limit 50 |
| 4. Real-time send and receive | `ChatServer.chat()`; client's network-reader thread |
| 5. Multithreading | One `ClientHandler` thread plus one writer thread per client |
| 6. Join/leave notifications | `ChatServer.register()` and `remove()` |
| 7. Unexpected disconnections | `finally` block in `ClientHandler.run()`, 30 s timeout, PING heartbeat |

## Protocol (one UTF-8 text line per message)
| Direction | Line |
|---|---|
| Client to server | first line: user name; then `MSG\|text`, `PING`, `QUIT` |
| Server to client | `OK`, `ERROR\|reason`, `MSG\|time\|name\|text`, `INFO\|time\|text`, `USERS\|a,b,c`, `PONG` |

## Design points
- `register`, `remove` and `chat` are `synchronized`, so threads cannot corrupt the user
  list and every client receives messages in the same order.
- Each client has a message queue and writer thread, so a slow client does not delay others.
- A closed or crashed client is noticed when its read ends or fails. A silent one (cable
  pulled) is noticed by the timeout, because a live client sends `PING` every 10 seconds.
- The client updates the window only through `SwingUtilities.invokeLater`.

## Testing performed
An automated socket-level test on one Linux machine passed: 10 simultaneous users;
600 messages sent in parallel with none lost and identical order; join and leave notices;
closed and reset connections; a silent client timing out; duplicate and invalid names refused.
The screenshots and video show the graphical client with 5 users on that machine.

## Limitations
No password login, encryption, private messages or saved history.
