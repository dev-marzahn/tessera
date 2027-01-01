package dev.marzahn.sankaku.api

class ImageRefusedException(val host: String) : Exception("Image refused by $host")
