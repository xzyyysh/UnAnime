package com.notanime.es.extractor

import java.io.IOException

class StreamUnavailableException(val reason: String) : IOException(reason)
