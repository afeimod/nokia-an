/* Single translation unit for stb_image.  The MRP runtime asks the
 * platform to decode image resources (mr_platEx code 3002); stb_image
 * provides the JPEG/PNG/BMP/GIF decoder used by that path. */
#define STB_IMAGE_IMPLEMENTATION
#define STBI_NO_STDIO
#define STBI_NO_THREAD_LOCALS
#include "stb_image.h"
