package org.joan.project.db.repositories

class NoEncontradoException(mensaje: String) : RuntimeException(mensaje)
class ConflictoException(mensaje: String) : RuntimeException(mensaje)
class ProhibidoException(mensaje: String) : RuntimeException(mensaje)
