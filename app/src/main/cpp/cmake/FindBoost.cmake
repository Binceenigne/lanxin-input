set(Boost_FOUND TRUE)
file(GLOB Boost_INCLUDE_DIRS LIST_DIRECTORIES TRUE "${DEPS}/boost/libs/*/include" "${DEPS}/boost/libs/numeric/*/include")
set(Boost_LIBRARIES Boost::regex)
