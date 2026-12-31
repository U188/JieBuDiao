# -*- coding: utf-8 -*-
"""Native half of HOST_ABI.md for Python spiders on Android (Chaquopy)."""
from java import jclass

_Host = jclass('com.iduanju.jiebudiao.tvbox.runtime.PyHost')
INSTANCE_ROUTING = True


def call(name, args_json):
    return _Host.call(name, args_json)
